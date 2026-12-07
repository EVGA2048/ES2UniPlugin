package com.etherstories.escore.gui.terminal;

import com.etherstories.escore.ES2UniPlugin;
import com.etherstories.escore.utils.ColorUtil;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客户端 UI 模组桥。通道 ecos:ui 是可选的：
 * - 没装模组的玩家永远不会进入 {@link #modPlayers}，终端继续用插件箱子界面。
 * - 服务端不需要安装模组，只通过 Bukkit 插件消息通道通信（Arclight 已支持）。
 * - ui-mode=plugin 时只回复 PLUGIN_ONLY，客户端不会打开自定义界面。
 */
public final class ClientUiBridge implements PluginMessageListener, Listener {

    public static final String CHANNEL = "ecos:ui";
    private static final Gson GSON = new Gson();
    private static final int MAX_PACKET = 30000;
    private static final int MAX_DEFINITION = 500_000;
    private static final int DEF_CHUNK = 12000; // base64 字符数

    private final ES2UniPlugin plugin;
    private final Set<UUID> modPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> failedPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, long[]> actionWindow = new ConcurrentHashMap<>();

    private final Set<UUID> workspaceUiPlayers=ConcurrentHashMap.newKeySet();
    private final Set<UUID> districtEditors=ConcurrentHashMap.newKeySet();
    private final Set<UUID> adminToastPlayers=ConcurrentHashMap.newKeySet();
    private final Set<UUID> searchPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> searches = ConcurrentHashMap.newKeySet();
    private final Map<UUID,Long> searchTimes=new ConcurrentHashMap<>();
    private final Map<UUID,String> appliedDefinitions=new ConcurrentHashMap<>();
    private final Set<UUID> definitionAckPlayers=ConcurrentHashMap.newKeySet();
    private final Set<UUID> historyPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> musicPlayers = ConcurrentHashMap.newKeySet();
    private org.bukkit.scheduler.BukkitTask musicTask;
    private final Set<UUID> workspacePlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> hudPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, HudState> hudStates = new ConcurrentHashMap<>();
    private org.bukkit.scheduler.BukkitTask hudTask;
    private record HudState(String world, String districtId, String district, int unread, int ping) {}

    private boolean installed;
    private JsonObject definition = new JsonObject();
    private byte[] definitionBytes = new byte[0];
    private String version = "";
    private String revision = "";
    private String publicationDate = "";
    private final UiRevision revisions;

    /** 可选：plugins/ES2UniPlugin/client/ 下的最新客户端模组 jar，按需通过 ecos:ui 下发。 */
    private byte[] modUpdateBytes;
    private String modUpdateVersion = "";
    private String modUpdateSha = "";
    private int modUpdateChunks;
    private final Map<UUID, String> modUpdateSent = new ConcurrentHashMap<>();

    public ClientUiBridge(ES2UniPlugin plugin) {
        this.plugin = plugin;
        this.revisions = new UiRevision(plugin.getDataFolder().toPath().resolve("ui-revision.properties"));
    }

    public void install() {
        if (!plugin.getConfigManager().isClientUiEnabled()) {
            plugin.getLogger().info("客户端 UI 通道已关闭（terminal.client-ui.enabled=false）");
            return;
        }
        loadDefinition();
        loadModUpdate();
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin, CHANNEL, this);
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL);
        Bukkit.getPluginManager().registerEvents(this, plugin);
        installed = true;
        hudTask = Bukkit.getScheduler().runTaskTimer(plugin, this::pollHud, 20L, 20L);
        musicTask = Bukkit.getScheduler().runTaskTimer(plugin,this::pollMusic, 10L, 5L);
        plugin.getLogger().info("客户端 UI 通道已注册: " + CHANNEL + "  uiVersion=" + version);
    }

    public void uninstall() {
        if (!installed) return;
        try { Bukkit.getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL, this); } catch (Throwable ignored) {}
        try { Bukkit.getMessenger().unregisterOutgoingPluginChannel(plugin, CHANNEL); } catch (Throwable ignored) {}
        if (musicTask != null) musicTask.cancel();
        musicTask = null; appliedDefinitions.clear();definitionAckPlayers.clear();historyPlayers.clear(); musicPlayers.clear(); searchPlayers.clear(); adminToastPlayers.clear(); districtEditors.clear();workspaceUiPlayers.clear(); searches.clear(); searchTimes.clear();
        if (hudTask != null) hudTask.cancel();
        hudTask = null;
        workspacePlayers.clear(); hudPlayers.clear(); hudStates.clear();
        installed = false;
    }

    public boolean reload() {
        if (!installed) return false;
        boolean loaded = loadDefinition();
        loadModUpdate();
        boolean useClient = plugin.getConfigManager().isClientUiEnabled() && isAutoMode();
        for (UUID id : modPlayers) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            if (useClient && !failedPlayers.contains(id)) {
                send(p, hello(true, null));
                if(!version.equals(appliedDefinitions.get(id)))sendDefinition(p);
                updateHud(p, true);
            }
            else {
                send(p, hello(false, null));
                closeScreen(p);
                hudStates.remove(id);
            }
        }
        return loaded;
    }

    public boolean isAvailable() {
        return installed;
    }

    public String version() {
        return version;
    }

    public String revision() { return revision; }

    private boolean isAutoMode() {
        return "auto".equals(plugin.getConfigManager().getTerminalUiMode());
    }

    /** 该玩家本次会话是否使用客户端 UI。 */
    public boolean useClientUi(Player player) {
        return installed
                && plugin.getConfigManager().isClientUiEnabled()
                && player != null
                && isAutoMode()
                && modPlayers.contains(player.getUniqueId())
                && !failedPlayers.contains(player.getUniqueId());
    }

    public int modPlayerCount() {
        return modPlayers.size();
    }

    public boolean knowsMod(Player player) {
        return player != null && modPlayers.contains(player.getUniqueId());
    }

    // ── 通道收发 ──────────────────────────────────────────────────────────────

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!CHANNEL.equals(channel) || message == null || message.length == 0) return;
        if (message.length > MAX_PACKET) return;
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(plugin,
                    () -> onPluginMessageReceived(channel, player, message));
            return;
        }
        JsonObject msg;
        try {
            msg = JsonParser.parseString(new String(message, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Throwable t) {
            return;
        }
        String type = str(msg, "t");
        switch (type) {
            case "HELLO" -> handleHello(player, msg);
            case "MOD_UPDATE_REQUEST" -> {
                String version = str(msg, "version");
                if (modUpdateBytes != null && modUpdateVersion.equals(version)) {
                    sendModUpdate(player);
                }
            }
            case "ACTION" -> handleAction(player, msg);
            case "DEF_APPLIED" -> {
                if(useClientUi(player)&&definitionAckPlayers.contains(player.getUniqueId())&&version.equals(str(msg,"version")))
                    appliedDefinitions.put(player.getUniqueId(),version);
            }
            case "FAILED" -> {
                if (!modPlayers.contains(player.getUniqueId())) return;
                if (!failedPlayers.add(player.getUniqueId())) return;
                plugin.getLogger().warning("客户端 UI 报错，玩家 " + player.getName() + " 回退箱子界面: "
                        + str(msg, "reason"));
                TerminalHub hub = plugin.getTerminalHub();
                if (hub != null && hub.session(player) != null) hub.refresh(player);
            }
            default -> { }
        }
    }

    private void handleHello(Player player, JsonObject msg) {
        int protocol = msg.has("protocol") ? msg.get("protocol").getAsInt() : 0;
        String clientVersion = str(msg, "uiVersion");
        plugin.getLogger().info("客户端 UI 握手: " + player.getName()
                + " protocol=" + protocol + " uiVersion=" + (clientVersion.isBlank() ? "(空)" : clientVersion));
        if (protocol != plugin.getConfigManager().getClientUiProtocol()) {
            send(player, hello(false, "协议版本不匹配，请更新客户端 UI 模组"));
            return;
        }
        if (!plugin.getConfigManager().isClientUiEnabled()) {
            send(player, hello(false, null));
            return;
        }
        modPlayers.add(player.getUniqueId());
        if("true".equals(str(msg,"definitionAck")))definitionAckPlayers.add(player.getUniqueId());else definitionAckPlayers.remove(player.getUniqueId());
        appliedDefinitions.put(player.getUniqueId(),clientVersion.matches("[0-9a-f]{16}")?clientVersion:"");
        if("true".equals(str(msg,"workspaceUi")))workspaceUiPlayers.add(player.getUniqueId());else workspaceUiPlayers.remove(player.getUniqueId());
        if("true".equals(str(msg,"districtEditor")))districtEditors.add(player.getUniqueId());else districtEditors.remove(player.getUniqueId());
        if("true".equals(str(msg,"adminToast")))adminToastPlayers.add(player.getUniqueId());else adminToastPlayers.remove(player.getUniqueId());
        if ("true".equals(str(msg,"menuSearch"))) searchPlayers.add(player.getUniqueId());
        else searchPlayers.remove(player.getUniqueId());
        if("true".equals(str(msg,"musicHistory")))historyPlayers.add(player.getUniqueId());else historyPlayers.remove(player.getUniqueId());
        if (msg.has("music") && msg.get("music").isJsonPrimitive() && msg.get("music").getAsBoolean())
            musicPlayers.add(player.getUniqueId());
        else musicPlayers.remove(player.getUniqueId());
        if (msg.has("workspace") && msg.get("workspace").isJsonPrimitive() && msg.get("workspace").getAsBoolean())
            workspacePlayers.add(player.getUniqueId());
        else workspacePlayers.remove(player.getUniqueId());
        if (msg.has("hud") && msg.get("hud").isJsonPrimitive() && msg.get("hud").getAsBoolean())
            hudPlayers.add(player.getUniqueId());
        else hudPlayers.remove(player.getUniqueId());
        failedPlayers.remove(player.getUniqueId());
        boolean auto = isAutoMode();
        send(player, hello(auto, null));
        announceModUpdateIfNeeded(player, msg);
        if (auto && !version.equals(clientVersion)) sendDefinition(player);
        if (auto) updateHud(player, true);
    }

    /** One shared AllMusic snapshot, no audio forwarding or duplicate playback. */
    private void pollMusic() {
        if (musicPlayers.isEmpty()) return;
        var hook = plugin.getAllMusicHook();
        boolean available = hook != null && hook.isAvailable();
        var now = available ? hook.getNowPlaying() : null;
        var ly = now != null && now.id()!=null && !now.id().isBlank() ? hook.getLyricNow() : null;
        JsonObject packet = new JsonObject();
        packet.addProperty("t","MUSIC_STATE");
        packet.addProperty("available",available);
        boolean playing = now != null && now.id()!=null && !now.id().isBlank();
        packet.addProperty("playing",playing);
        if (playing) {
            packet.addProperty("id",musicText(now.id(),128));
            packet.addProperty("api",musicText(now.api(),50));
            packet.addProperty("name",musicText(now.name(),256));
            packet.addProperty("artist",musicText(now.author(),256));
            packet.addProperty("album",musicText(now.album(),256));
            packet.addProperty("cover",musicText(now.pic(),2048));
            packet.addProperty("caller",musicText(now.caller(),128));
            packet.addProperty("queue",now.queueSize());
            packet.addProperty("lyric",ly==null?"":musicText(ly.lyric(),512));
            packet.addProperty("translation",ly==null?"":musicText(ly.tlyric(),512));
            packet.addProperty("previous",ly==null?"":musicText(ly.prev(),512));
            packet.addProperty("next",ly==null?"":musicText(ly.next(),512));
            packet.addProperty("position",ly==null?0:Math.max(0,ly.nowMs()));
            packet.addProperty("duration",ly==null?0:Math.max(0,ly.allMs()));
        }
        for (UUID id : musicPlayers) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !useClientUi(p)) continue;
            // AllMusic's per-player mute state remains authoritative.
            packet.addProperty("muted",available && hook.isMuted(p));
            send(p,packet);
        }
    }
    private static String musicText(String s,int max) {
        if(s==null)return "";
        return s.length()>max?s.substring(0,max):s;
    }

    public boolean adminNotice(Player p,String title,String body){
        if(!p.hasPermission("es2uni.admin")||!canHud(p)||!adminToastPlayers.contains(p.getUniqueId()))return false;
        JsonObject o=new JsonObject();o.addProperty("t","HUD_EVENT");o.addProperty("kind","admin");
        o.addProperty("title",title);o.addProperty("body",body);
        return send(p,o);
    }

    public void sendDistrictDraft(Player p){
        if(!useClientUi(p)||!districtEditors.contains(p.getUniqueId()))return;
        JsonObject o=districtDraft(p);o.addProperty("t","DISTRICT_DRAFT");send(p,o);
    }
    private boolean pHasDistrictEditor(Player p){return p.hasPermission("es2uni.admin")&&districtEditors.contains(p.getUniqueId());}
    private JsonObject districtDraft(Player p){
        JsonObject o=new JsonObject();
        var d=plugin.getRegionManager().draft(p);
        JsonArray points=new JsonArray();o.add("points",points);
        if(d==null)return o;
        o.addProperty("world",d.world());o.addProperty("closed",d.closed());o.addProperty("y",d.y());
        var world=Bukkit.getWorld(d.world());
        if(world!=null)o.addProperty("dimension",world.getKey().toString());
        for(var v:d.points()){JsonArray point=new JsonArray();point.add(v.x());point.add(v.z());points.add(point);}
        var r=plugin.getRegionManager().district(d.target());
        if(r!=null&&r.hasSpawn()){JsonArray spawn=new JsonArray();spawn.add(r.spawnX());spawn.add(r.spawnZ());o.add("spawn",spawn);}
        return o;
    }
    private boolean hudEnabled(String kind) {
        try {
            JsonObject hud = definition.has("hud") ? definition.getAsJsonObject("hud") : new JsonObject();
            return (!hud.has("enabled") || hud.get("enabled").getAsBoolean())
                    && (!hud.has(kind) || hud.get(kind).getAsBoolean());
        } catch (RuntimeException ex) { return false; }
    }

    private boolean canHud(Player p) {
        return useClientUi(p) && hudPlayers.contains(p.getUniqueId()) && hudEnabled("enabled");
    }

    /** True only when a capable client receives the event; older clients retain chat. */
    public boolean friendNotice(Player recipient, String friend, boolean online) {
        if (!canHud(recipient) || !hudEnabled("friends")) return false;
        JsonObject o = new JsonObject();
        o.addProperty("t", "HUD_EVENT");
        o.addProperty("kind", "friend");
        o.addProperty("title", online ? "好友上线" : "好友离线");
        o.addProperty("body", plain(friend));
        Player source = Bukkit.getPlayerExact(friend);
        if(source != null) o.addProperty("uuid",source.getUniqueId().toString());
        o.addProperty("online", online);
        return send(recipient,o);
    }

    private int tickerTick;
    private void pollHud() {
        if(++tickerTick>=5){
            tickerTick=0;
            for(UUID id:workspaceUiPlayers){
                Player p=Bukkit.getPlayer(id);
                if(p==null||!useClientUi(p)||plugin.getTerminalHub().session(p)==null)continue;
                JsonObject packet=new JsonObject();packet.addProperty("t","TICKER");packet.add("ticker",ticker(p));send(p,packet);
            }
        }
        for (UUID id : hudPlayers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline()) updateHud(p,false);
        }
    }

    private void updateHud(Player p, boolean snapshot) {
        UUID id = p.getUniqueId();
        if (!canHud(p)) {
            if (hudStates.remove(id) != null && useClientUi(p)) {
                JsonObject clear = new JsonObject();
                clear.addProperty("t","HUD_CLEAR");
                send(p,clear);
            }
            return;
        }
        if (plugin.getRegionManager() == null || plugin.getMailManager() == null) return;
        var loc = p.getLocation();
        String world = loc.getWorld().getName();
        var district = plugin.getRegionManager().getLocation(world,loc.getBlockX(),loc.getBlockZ()).district();
        String districtId = district == null ? "" : district.id();
        String districtName = district == null ? "" : plain(district.name());
        int unread = plugin.getMailManager().unreadCount(id);
        int ping = Math.max(0,p.getPing());
        HudState old = hudStates.get(id);
        // Suppress jitter from ping samples; publish if a meaningful change occurs.
        if (old != null && Math.abs(ping-old.ping()) < 10) ping=old.ping();
        HudState next = new HudState(world,districtId,districtName,unread,ping);
        if (!snapshot && next.equals(old)) return;
        hudStates.put(id,next);
        JsonObject o = new JsonObject();
        o.addProperty("t","HUD_STATE");
        o.addProperty("region",hudEnabled("region") ? districtName : "");
        o.addProperty("world",world);
        o.addProperty("unread",unread);
        o.addProperty("ping",ping);
        o.addProperty("regionChanged",hudEnabled("region") && !snapshot && old != null
                && (!world.equals(old.world()) || !districtId.equals(old.districtId())));
        o.addProperty("newMail",hudEnabled("mail") && !snapshot && old != null && unread > old.unread());
        send(p,o);
    }

    private JsonObject hello(boolean auto, String error) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "HELLO_OK");
        o.addProperty("mode", auto ? "auto" : "plugin");
        o.addProperty("protocol", plugin.getConfigManager().getClientUiProtocol());
        o.addProperty("uiVersion", version);
        o.addProperty("revision", revision);
        o.addProperty("publicationDate", publicationDate);
        o.addProperty("needDef", auto);
        if (error != null) o.addProperty("error", error);
        return o;
    }

    private void handleAction(Player player, JsonObject msg) {
        if (!useClientUi(player)) return;
        if (!allowAction(player)) return;
        String action = str(msg, "action");
        String raw = str(msg, "raw");
        if (action.isBlank() || action.length() > 64 || raw.length() > 256) return;
        TerminalHub hub = plugin.getTerminalHub();
        if (hub == null || hub.session(player) == null) return;
        try {
            if("district.move".equals(action)){
                if(!pHasDistrictEditor(player)||!"admin-region".equals(hub.session(player).pageId()))return;
                String[] parts=raw.split(",",-1);
                if(parts.length!=3)return;
                String error=plugin.getRegionManager().moveVertex(player,Integer.parseInt(parts[0]),Integer.parseInt(parts[1]),Integer.parseInt(parts[2]));
                hub.session(player).put("district-error",error);
                hub.refresh(player);return;
            }
            if("music.history.play".equals(action)){
                if(!historyPlayers.contains(player.getUniqueId())||!"music-history".equals(hub.session(player).pageId()))return;
                String[] parts=raw.split("[|]",-1);
                if(parts.length!=2||!parts[0].matches("[A-Za-z0-9_-]{0,50}")||!parts[1].matches("[A-Za-z0-9_-]{1,100}")){
                    searchStatus(player,"歌曲 ID 无效",false);return;
                }
                var hook=plugin.getAllMusicHook();
                if(!hook.ensureHooked(plugin.getLogger())){searchStatus(player,"音乐服务未连接",false);return;}
                if(!hook.hasMusicApi(parts[0])){searchStatus(player,"音乐来源不可用",false);return;}
                // Use the same AllMusic command path and permissions as ordinary ID requests.
                hook.addById(plugin,player,parts[0],parts[1]);
                searchStatus(player,"已提交点歌请求",false);
                return;
            }
            if(searchPlayers.contains(player.getUniqueId()) && handleMusicAction(player,hub,action,raw))return;
            hub.click(player, action, raw);
        } catch (Throwable t) {
            plugin.getLogger().warning("客户端 UI 动作失败 " + player.getName() + " / " + action + ": " + t);
            if(action.startsWith("music.")||action.startsWith("ms."))searchStatus(player,"音乐请求失败",false);
        }
    }

    private void searchStatus(Player p,String message,boolean busy) {
        JsonObject o=new JsonObject();
        o.addProperty("t","SEARCH_STATUS");o.addProperty("message",message);o.addProperty("busy",busy);
        send(p,o);
    }
    private boolean handleMusicAction(Player p,TerminalHub hub,String action,String raw) {
        TerminalSession session=hub.session(p);
        String page=session.pageId();
        boolean searchPage="music-search".equals(page);
        if(!searchPage&&!"music".equals(page))return false;
        UUID id=p.getUniqueId();
        var hook=plugin.getAllMusicHook();
        if("music.search".equals(action)||"ms.retry".equals(action)){
            String query=raw.trim();
            if(query.isBlank()||query.length()>100)return true;
            if(!hook.ensureHooked(plugin.getLogger())){searchStatus(p,"AllMusic 未连接",false);return true;}
            if(!hook.hasSearchApi()){searchStatus(p,"音乐服务未配置",false);return true;}
            long now=System.currentTimeMillis();
            if(searches.contains(id)){searchStatus(p,"上一请求仍在处理",false);return true;}
            if(now-searchTimes.getOrDefault(id,0L)<1500){searchStatus(p,"请求过于频繁",false);return true;}
            searchTimes.put(id,now); searches.add(id);
            searchStatus(p,"搜索中",true);
            long requestTime=now;
            Bukkit.getScheduler().runTaskLater(plugin,()->{
                if(searches.contains(id)&&searchTimes.getOrDefault(id,0L)==requestTime&&hub.session(p)==session&&page.equals(session.pageId()))
                    searchStatus(p,"音乐服务响应超时",false);
            },300L);
            String name=p.getName();
            Bukkit.getScheduler().runTaskAsynchronously(plugin,()->{
                com.etherstories.escore.hooks.AllMusicHook.SearchPack result;
                try{result=hook.searchByName(name,query);}catch(Throwable ex){result=null;}
                final var response=result;
                Bukkit.getScheduler().runTask(plugin,()->{
                    searches.remove(id);
                    if(!p.isOnline()||!useClientUi(p)||hub.session(p)!=session||!page.equals(session.pageId()))return;
                    if(response==null){searchStatus(p,"音乐服务暂不可用",false);return;}
                    plugin.getMusicSearchResultGUI().cache(p,response.songs());
                    session.put("music-query",query);
                    searchStatus(p,"",false);
                    hub.open(p,"music-search");
                });
            });
            return true;
        }
        if(searchPage&&("ms.prev".equals(action)||"ms.next".equals(action))){
            if(searches.contains(id))return true;
            searches.add(id);
            String name=p.getName();
            searchStatus(p,"搜索中",true);
            Bukkit.getScheduler().runTaskAsynchronously(plugin,()->{
                var result=hook.flipSearch(name,"ms.next".equals(action));
                Bukkit.getScheduler().runTask(plugin,()->{
                    searches.remove(id);
                    if(!p.isOnline()||!useClientUi(p)||hub.session(p)!=session||!page.equals(session.pageId()))return;
                    searchStatus(p,result==null?"音乐服务暂不可用":"",false);
                    if(result!=null){plugin.getMusicSearchResultGUI().cache(p,result.songs());hub.refresh(p);}
                });
            });
            return true;
        }
        if(searchPage&&"ms.play".equals(action)){
            if(searches.contains(id))return true;
            int index;
            try{index=Integer.parseInt(raw);}catch(NumberFormatException ex){return true;}
            var songs=plugin.getMusicSearchResultGUI().cached(p);
            if(index<0||index>=songs.size())return true;
            var song=songs.get(index);
            // Submit the displayed song ID, rather than a mutable search index.
            if(song.id()==null||!song.id().matches("[A-Za-z0-9_-]{1,100}")){
                searchStatus(p,"歌曲 ID 无效",false);return true;
            }
            hook.addById(plugin,p,song.id());
            searchStatus(p,"",false);
            return true;
        }
        if("music".equals(page)&&"music.id".equals(action)&&!raw.isBlank()){
            if(raw.length()<=100&&raw.matches("[A-Za-z0-9_-]+")){
                hook.addById(plugin,p,raw);
                searchStatus(p,"",false);
            }else searchStatus(p,"歌曲 ID 无效",false);
            return true;
        }
        return false;
    }

    private boolean allowAction(Player player) {
        long now = System.currentTimeMillis();
        long[] win = actionWindow.computeIfAbsent(player.getUniqueId(), id -> new long[]{now, 0});
        synchronized (win) {
            if (now - win[0] > 1000) {
                win[0] = now;
                win[1] = 0;
            }
            if (win[1] >= 12) return false;
            win[1]++;
            return true;
        }
    }

    // ── 下发 ─────────────────────────────────────────────────────────────────

    public void openScreen(Player player, TerminalSession session) {
        send(player, buildScreen(player, session));
    }

    public void refreshScreen(Player player, TerminalSession session) {
        send(player, buildScreen(player, session));
    }

    public void closeScreen(Player player) {
        JsonObject o = new JsonObject();
        o.addProperty("t", "CLOSE");
        send(player, o);
    }

    private JsonObject buildScreen(Player player, TerminalSession session) {
        TerminalHub hub = plugin.getTerminalHub();
        TerminalPage page = hub == null || session == null ? null : hub.page(session.pageId());
        JsonObject o = new JsonObject();
        o.addProperty("t", "SCREEN");
        o.addProperty("page", session == null || session.pageId() == null ? "" : session.pageId());
        o.addProperty("title", page == null ? "ECOS" : plain(page.label()));
        o.add("ticker",ticker(player));
        if(historyPlayers.contains(player.getUniqueId()))o.addProperty("musicHistory",true);
        if(workspaceUiPlayers.contains(player.getUniqueId())&&session!=null&&"insurance".equals(session.pageId()))o.add("backup",backupPreview(player));
        if(workspaceUiPlayers.contains(player.getUniqueId())&&session!=null&&"checkin".equals(session.pageId()))o.add("calendar",calendar(player,session));
        if(session!=null&&"aura".equals(session.pageId())){
            var equipped=plugin.getAuraManager().getEquipped(player.getUniqueId());
            o.addProperty("equippedAura",equipped==null?"":equipped.name());
        }
        if(session!=null&&"admin-region".equals(session.pageId())&&pHasDistrictEditor(player))o.add("district",districtDraft(player));
        if(searchPlayers.contains(player.getUniqueId()) && session!=null &&
                List.of("music","music-search").contains(session.pageId())){
            o.addProperty("menuSearch",true);
            o.addProperty("query",java.util.Objects.toString(session.get("music-query"),""));
        }

        if(session!=null&&workspaceUiPlayers.contains(player.getUniqueId())&&player.hasPermission("es2uni.admin")){
            switch(session.pageId()){
                case "admin-grant-player" -> {o.addProperty("formAction","grant.lookup");o.addProperty("formHint","离线玩家用户名");o.addProperty("formButton","查找");}
                case "admin-grant-confirm" -> {o.addProperty("formAction","grant.amount");o.addProperty("formHint","发放数量");o.addProperty("formButton","设置");o.addProperty("formValue",java.util.Objects.toString(session.get("grant-count"),"1"));}
                case "admin-region-name" -> {o.addProperty("formAction","district.name");o.addProperty("formHint","地区名称");o.addProperty("formButton","保存");}
            }
        }
        List<String> header = page == null ? List.of() : page.header(player, session);
        List<String> text = new ArrayList<>();
        for (String line : header) {
            String p = plain(line);
            if (!p.isBlank()) text.add(p);
        }
        if (!text.isEmpty()) o.addProperty("subtitle", text.remove(0));

        JsonArray textArr = new JsonArray();
        for (String line : text) textArr.add(line);
        o.add("text", textArr);

        boolean workspace = workspacePlayers.contains(player.getUniqueId());
        List<TerminalPage> nav = hub == null ? List.of() : workspace ? hub.bookmarkPages(player) : hub.visiblePages(player);
        Set<String> navIds = new java.util.HashSet<>();
        for (TerminalPage entry : nav) navIds.add(entry.id());
        if (workspace && session != null && "home-screen".equals(session.pageId())) o.add("profile", profile(player));
        JsonArray trail = new JsonArray();
        String root = "";
        if (hub != null && session != null) {
            for (String id : session.trail()) {
                TerminalPage node = hub.page(id);
                if (node == null) continue;
                if (navIds.contains(id)) root = id;
                JsonObject entry = new JsonObject();
                entry.addProperty("id", id);
                entry.addProperty("label", plain(node.label()));
                trail.add(entry);
            }
        }
        o.add("trail", trail);
        o.addProperty("back", session != null && (!"home-screen".equals(session.pageId())
                && (page == null || !navIds.contains(page.id()) || session.hasBack())));
        o.addProperty("root", root.isEmpty() ? "home-screen" : root);

        JsonArray tabs = new JsonArray();
        if (hub != null) {
            for (TerminalPage tab : nav) {
                JsonObject t = new JsonObject();
                t.addProperty("id", tab.id());
                t.addProperty("label", "music".equals(tab.id()) ? "音乐" : plain(tab.label()));
                t.addProperty("active", tab.id().equals(root.isEmpty() ? "home-screen" : root));
                if ("inbox".equals(tab.id())) t.addProperty("count", plugin.getMailManager().unreadCount(player.getUniqueId()));
                tabs.add(t);
            }
        }
        o.add("tabs", tabs);

        JsonArray buttons = new JsonArray();
        if (page != null) {
            for (TerminalButton button : page.buttons(player, session)) {
                JsonObject b = new JsonObject();
                b.addProperty("label", plain(button.label()));
                b.addProperty("hint", plain(button.hover()));
                b.addProperty("action", "info".equals(button.id())?"":button.id());
                b.addProperty("raw", button.raw() == null ? "" : button.raw());
                if("sel.go".equals(button.id())||"grant.pick".equals(button.id())){
                    Player target=Bukkit.getPlayerExact(button.raw());
                    if(target!=null&&player.canSee(target))b.addProperty("avatar",target.getUniqueId().toString());
                }
                buttons.add(b);
            }
        }
        o.add("buttons", buttons);
        return o;
    }

    private JsonArray ticker(Player p){
        JsonArray rows=new JsonArray();
        var stats=plugin.getTradeStatsManager();
        rows.add("在线 "+Bukkit.getOnlinePlayers().size()+" 人");
        rows.add("今日交易额 "+plugin.getVaultHook().format(stats.getTotalVolume()));
        rows.add("商店交易额 "+plugin.getVaultHook().format(stats.getQsVolume()));
        rows.add("今日税收 "+plugin.getVaultHook().format(stats.getTaxCollected()));
        rows.add("商店税收 "+plugin.getVaultHook().format(stats.getQsTax()));
        rows.add("未读邮件 "+plugin.getMailManager().unreadCount(p.getUniqueId()));
        return rows;
    }
    private JsonObject calendar(Player p,TerminalSession s){
        var today=com.etherstories.escore.managers.CheckInManager.today();
        java.time.YearMonth ym=java.time.YearMonth.from(today);
        try{ym=java.time.YearMonth.parse(s.get("ck-ym"));}catch(RuntimeException ignored){}
        var cm=plugin.getCheckInManager();var result=new JsonObject();
        result.addProperty("month",ym.toString());result.addProperty("start",ym.atDay(1).getDayOfWeek().getValue()-1);
        result.addProperty("days",ym.lengthOfMonth());result.addProperty("today",today.toString());
        result.addProperty("streak",cm.getStreak(p.getUniqueId()));result.addProperty("tickets",cm.getMakeupTickets(p.getUniqueId()));
        JsonArray checked=new JsonArray();for(int d:cm.getCheckedDaysInMonth(p.getUniqueId(),ym))checked.add(d);
        result.add("checked",checked);return result;
    }
    private JsonObject backupPreview(Player p){
        var manager=plugin.getInsuranceManager();var b=manager.recoveryPreview(p.getUniqueId());
        JsonObject o=new JsonObject();
        if(b==null)return o;
        o.addProperty("time",b.timeLabel());o.addProperty("count",b.itemCount());o.addProperty("status",manager.claimStatus(p.getUniqueId()));
        o.addProperty("pinned",manager.hasRecoveryPreview(p.getUniqueId()));
        o.add("storage",itemPreview(b.contents,36));o.add("armor",itemPreview(b.armor,4));
        o.add("offhand",itemPreview(new org.bukkit.inventory.ItemStack[]{b.offhand},1));
        return o;
    }
    private JsonArray itemPreview(org.bukkit.inventory.ItemStack[] items,int size){
        JsonArray arr=new JsonArray();
        for(int i=0;i<size;i++){
            JsonObject o=new JsonObject();
            var item=items!=null&&i<items.length?items[i]:null;
            if(item!=null&&!item.getType().isAir()){
                o.addProperty("id",item.getType().getKey().toString());o.addProperty("count",item.getAmount());
                String label=item.hasItemMeta()&&item.getItemMeta().hasDisplayName()?plain(item.getItemMeta().getDisplayName()):item.getType().name();
                o.addProperty("name",label.length()>100?label.substring(0,100):label);
            }
            arr.add(o);
        }
        return arr;
    }
    private JsonObject profile(Player player) {
        UUID id = player.getUniqueId();
        JsonObject result = new JsonObject();
        result.addProperty("name",player.getName());
        String status = plugin.getStatusManager().getStatus(id);
        result.addProperty("signature",status == null ? "" : plain(status));
        JsonArray fields = new JsonArray();
        var loc = player.getLocation();
        var district = plugin.getRegionManager().getLocation(loc.getWorld().getName(),loc.getBlockX(),loc.getBlockZ()).district();
        field(fields,"region","地区",district == null ? "未划分地区" : plain(district.name()));
        field(fields,"state","状态",plugin.getAfkManager().isAFK(player) ? "离开" : "在线");
        field(fields,"balance","钱包",plugin.getVaultHook().isEnabled()
                ? plugin.getVaultHook().format(plugin.getVaultHook().getBalance(player)) : "未启用");
        int unread = plugin.getMailManager().unreadCount(id);
        field(fields,"mail","未读邮件",Integer.toString(unread));
        var friends = plugin.getFriendManager().getFriends(id);
        long online = friends.stream().map(Bukkit::getPlayer).filter(p -> p != null && p.isOnline() && player.canSee(p)).count();
        field(fields,"friends","在线好友",online + " / " + friends.size());
        field(fields,"playtime","游戏时长",plugin.getPlaytimeManager().getFormatted(player));
        field(fields,"checkin","今日签到",plugin.getCheckInManager().hasCheckedInToday(id) ? "已签到" : "未签到");
        field(fields,"ping","延迟",player.getPing() + " ms");
        Integer power=com.etherstories.escore.hooks.McMmoHook.powerLevel(player);
        if(power!=null)field(fields,"mcmmo","mcMMO 总等级",Integer.toString(power));
        result.add("fields",fields);
        return result;
    }

    private static void field(JsonArray target,String id,String label,String value) {
        JsonObject row = new JsonObject();
        row.addProperty("id",id);
        row.addProperty("label",label);
        row.addProperty("value",plain(value));
        target.add(row);
    }

    // ── 客户端模组更新 ───────────────────────────────────────────────────────

    /** 从 plugins/ES2UniPlugin/client/ 读取最新的 ecos-ui-<version>.jar。 */
    private void loadModUpdate() {
        modUpdateBytes = null;
        modUpdateVersion = "";
        modUpdateSha = "";
        modUpdateChunks = 0;
        if (!plugin.getConfigManager().isClientUpdateEnabled()) {
            return;
        }
        File dir = new File(plugin.getDataFolder(), plugin.getConfigManager().getClientUpdateDirectory());
        File[] files = dir.listFiles((d, name) -> name.startsWith("ecos-ui-") && name.endsWith(".jar"));
        File best = null;
        String bestVersion = null;
        if (files != null) {
            for (File file : files) {
                String name = file.getName();
                String version = name.substring("ecos-ui-".length(), name.length() - ".jar".length());
                if (!version.matches("[0-9A-Za-z._-]{1,40}")) continue;
                if (bestVersion == null || compareVersions(version, bestVersion) > 0) {
                    best = file;
                    bestVersion = version;
                }
            }
        }
        if (best == null) {
            plugin.getLogger().info("客户端更新: 未找到 " + dir.getPath() + "/ecos-ui-*.jar");
            return;
        }
        try {
            byte[] bytes = Files.readAllBytes(best.toPath());
            if (bytes.length < 1024 || bytes.length > 5_000_000) {
                plugin.getLogger().warning("客户端更新: 忽略异常的 jar 大小 " + bytes.length + "B: " + best.getName());
                return;
            }
            String base64 = Base64.getEncoder().encodeToString(bytes);
            modUpdateBytes = bytes;
            modUpdateVersion = bestVersion;
            modUpdateSha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            modUpdateChunks = (base64.length() + DEF_CHUNK - 1) / DEF_CHUNK;
            plugin.getLogger().info("客户端更新: 已加载 " + best.getName()
                    + " (" + bytes.length + "B, " + modUpdateChunks + " chunks)");
        } catch (Throwable t) {
            plugin.getLogger().warning("客户端更新: 读取 " + best.getName() + " 失败: " + t);
        }
    }

    /**
     * 只在 HELLO 时告诉客户端“有更新”，不立刻传 jar。客户端打开 ECOS 菜单时再发
     * MOD_UPDATE_REQUEST，避免没打开菜单的玩家也白白下载几百 KB。
     */
    private void announceModUpdateIfNeeded(Player player, JsonObject hello) {
        if (modUpdateBytes == null || modUpdateVersion.isBlank()) return;
        if (!plugin.getConfigManager().isClientUpdateEnabled()) return;
        String clientMod = str(hello, "mod");
        if (clientMod.isBlank()) return;
        if (compareVersions(clientMod, modUpdateVersion) >= 0) return;
        if (modUpdateVersion.equals(modUpdateSent.get(player.getUniqueId()))) return;
        JsonObject available = new JsonObject();
        available.addProperty("t", "MOD_UPDATE_AVAILABLE");
        available.addProperty("version", modUpdateVersion);
        available.addProperty("sha256", modUpdateSha);
        available.addProperty("size", modUpdateBytes.length);
        available.addProperty("total", modUpdateChunks);
        if (send(player, available)) {
            modUpdateSent.put(player.getUniqueId(), modUpdateVersion);
            plugin.getLogger().info("客户端更新: 通知 " + player.getName() + " "
                    + clientMod + " → " + modUpdateVersion + "（等待打开菜单）");
        }
    }

    private boolean sendModUpdate(Player player) {
        String base64 = Base64.getEncoder().encodeToString(modUpdateBytes);
        String transfer = UUID.randomUUID().toString();
        JsonObject begin = new JsonObject();
        begin.addProperty("t", "MOD_UPDATE");
        begin.addProperty("transfer", transfer);
        begin.addProperty("version", modUpdateVersion);
        begin.addProperty("sha256", modUpdateSha);
        begin.addProperty("size", modUpdateBytes.length);
        begin.addProperty("total", modUpdateChunks);
        begin.addProperty("encodedLength", base64.length());
        boolean delivered = send(player, begin);
        for (int i = 0; i < modUpdateChunks; i++) {
            int from = i * DEF_CHUNK;
            int to = Math.min(base64.length(), from + DEF_CHUNK);
            JsonObject chunk = new JsonObject();
            chunk.addProperty("t", "MOD_CHUNK");
            chunk.addProperty("transfer", transfer);
            chunk.addProperty("i", i);
            chunk.addProperty("data", base64.substring(from, to));
            delivered = send(player, chunk) && delivered;
        }
        JsonObject end = new JsonObject();
        end.addProperty("t", "MOD_UPDATE_END");
        end.addProperty("transfer", transfer);
        return send(player, end) && delivered;
    }

    /** 只比较数字段，0.9.10 > 0.9.9；非数字段按不区分大小写的字典序。 */
    private static int compareVersions(String left, String right) {
        String[] a = left.split("[^0-9A-Za-z]+");
        String[] b = right.split("[^0-9A-Za-z]+");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            String x = i < a.length ? a[i] : "0";
            String y = i < b.length ? b[i] : "0";
            int compare;
            if (x.matches("\\d+") && y.matches("\\d+")) {
                try {
                    compare = Integer.compare(Integer.parseInt(x), Integer.parseInt(y));
                } catch (NumberFormatException overflow) {
                    compare = x.length() != y.length() ? Integer.compare(x.length(), y.length()) : x.compareTo(y);
                }
            } else {
                compare = x.compareToIgnoreCase(y);
            }
            if (compare != 0) return compare;
        }
        return 0;
    }

    private void sendDefinition(Player player) {
        if (definitionBytes.length == 0) return;
        String transfer = UUID.randomUUID().toString();
        String b64 = Base64.getEncoder().encodeToString(definitionBytes);
        int total = Math.max(1, (b64.length() + DEF_CHUNK - 1) / DEF_CHUNK);
        JsonObject begin = new JsonObject();
        begin.addProperty("t", "DEF_BEGIN");
        begin.addProperty("transfer", transfer);
        begin.addProperty("total", total);
        begin.addProperty("encodedLength",b64.length());
        begin.addProperty("version", version);
        begin.addProperty("revision", revision);
        begin.addProperty("publicationDate", publicationDate);
        boolean delivered=send(player, begin);
        for (int i = 0; i < total; i++) {
            int from = i * DEF_CHUNK;
            int to = Math.min(b64.length(), from + DEF_CHUNK);
            JsonObject chunk = new JsonObject();
            chunk.addProperty("t", "DEF_CHUNK");
            chunk.addProperty("transfer", transfer);
            chunk.addProperty("i", i);
            chunk.addProperty("data", b64.substring(from, to));
            delivered=send(player, chunk)&&delivered;
        }
        JsonObject end = new JsonObject();
        end.addProperty("t", "DEF_END");
        end.addProperty("transfer", transfer);
        delivered=send(player, end)&&delivered;
        if(delivered&&!definitionAckPlayers.contains(player.getUniqueId()))appliedDefinitions.put(player.getUniqueId(),version);
    }

    private boolean send(Player player, JsonObject payload) {
        if (player == null || !player.isOnline()) return false;
        byte[] bytes = GSON.toJson(payload).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_PACKET) {
            plugin.getLogger().warning("客户端 UI 包过大，已丢弃: " + bytes.length + "B");
            return false;
        }
        try {
            player.sendPluginMessage(plugin, CHANNEL, bytes);
            return true;
        } catch (Throwable t) {
            plugin.getLogger().warning("发送客户端 UI 包失败: " + t);
            return false;
        }
    }

    // ── 定义文件与版本 ───────────────────────────────────────────────────────

    private boolean loadDefinition() {
        File file = new File(plugin.getDataFolder(), "ui.json");
        if (!file.exists()) {
            try {
                plugin.saveResource("ui.json", false);
            } catch (Throwable ignored) {}
        }
        try {
            if (Files.size(file.toPath()) > MAX_DEFINITION) throw new IllegalArgumentException("ui.json too large");
            byte[] nextBytes = Files.readAllBytes(file.toPath());
            JsonObject next = JsonParser.parseString(new String(nextBytes, StandardCharsets.UTF_8)).getAsJsonObject();
            int schema = next.has("schema") ? next.get("schema").getAsInt() : 1;
            if (schema == 1) {
                File backup = new File(plugin.getDataFolder(), "ui.schema1.json.bak");
                if (!backup.exists()) Files.copy(file.toPath(), backup.toPath());
                else if (!java.util.Arrays.equals(Files.readAllBytes(backup.toPath()), nextBytes)) {
                    backup = new File(plugin.getDataFolder(), "ui.schema1." + System.currentTimeMillis() + ".json.bak");
                    Files.copy(file.toPath(), backup.toPath());
                }
                plugin.saveResource("ui.json", true);
                nextBytes = Files.readAllBytes(file.toPath());
                next = JsonParser.parseString(new String(nextBytes, StandardCharsets.UTF_8)).getAsJsonObject();
                schema = next.get("schema").getAsInt();
                plugin.getLogger().info("ECOS UI schema 1 已备份并升级至 schema 2");
            }
            if (schema == 2 && !next.has("layoutRevision") && next.has("templates")
                    && next.getAsJsonObject("templates").has("pages")
                    && next.getAsJsonObject("templates").getAsJsonObject("pages").has("overview")) {
                // Preserve the previous file and custom theme/motion while replacing the obsolete navigation tree.
                try (var in = plugin.getResource("ui.json")) {
                    if (in != null) {
                        JsonObject fresh = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                        for (String key : List.of("theme", "motion", "window"))
                            if (next.has(key)) fresh.add(key, next.get(key));
                        File backup = new File(plugin.getDataFolder(), "ui.layout1." + System.currentTimeMillis() + ".json.bak");
                        Files.copy(file.toPath(), backup.toPath());
                        nextBytes = GSON.toJson(fresh).getBytes(StandardCharsets.UTF_8);
                        Files.write(file.toPath(), nextBytes);
                        next = fresh;
                    }
                }
            }
            if (schema == 2 && !next.has("visualRevision")) {
                // Add new capabilities without erasing custom templates or HUD settings.
                try (var in = plugin.getResource("ui.json")) {
                    if (in != null) {
                        JsonObject fresh = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                        for (String key : List.of("hud","icons"))
                            if (!next.has(key)) next.add(key,fresh.get(key));
                        JsonObject shell = next.has("shell") && next.get("shell").isJsonObject()
                                ? next.getAsJsonObject("shell") : new JsonObject();
                        if (!shell.has("cornerMark")) shell.addProperty("cornerMark",true);
                        if (!shell.has("caption") || "ETHERSTORIES".equals(str(shell,"caption")))
                            shell.addProperty("caption","ETHARIA / CIVIC NETWORK");
                        next.add("shell",shell);
                        next.addProperty("visualRevision",1);
                        File backup = new File(plugin.getDataFolder(), "ui.visual0." + System.currentTimeMillis() + ".json.bak");
                        Files.copy(file.toPath(),backup.toPath());
                        nextBytes = GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                        Files.write(file.toPath(),nextBytes);
                    }
                }
            }
            if (schema == 2 && !next.has("workspaceRevision")) {
                try (var in = plugin.getResource("ui.json")) {
                    if (in != null) {
                        JsonObject fresh = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                        JsonObject shell = next.has("shell") && next.get("shell").isJsonObject() ? next.getAsJsonObject("shell") : new JsonObject();
                        shell.addProperty("navigation","bookmarks");
                        shell.addProperty("bookmarkPull",9);
                        shell.addProperty("railWidth",98);
                        next.add("shell",shell);
                        JsonObject templates = next.has("templates") && next.get("templates").isJsonObject() ? next.getAsJsonObject("templates") : new JsonObject();
                        JsonObject pages = templates.has("pages") && templates.get("pages").isJsonObject() ? templates.getAsJsonObject("pages") : new JsonObject();
                        pages.add("home-screen",fresh.getAsJsonObject("templates").getAsJsonObject("pages").get("home-screen"));
                        templates.add("pages",pages);
                        next.add("templates",templates);
                        if (!next.has("workspace")) next.add("workspace",fresh.get("workspace"));
                        JsonObject motion = next.has("motion") && next.get("motion").isJsonObject() ? next.getAsJsonObject("motion") : new JsonObject();
                        if (!motion.has("bookmark")) motion.addProperty("bookmark",160);
                        if (!motion.has("openStyle") || "sequence".equals(str(motion,"openStyle"))) {
                            motion.addProperty("openStyle","simple");
                            if (!motion.has("open") || "340".equals(str(motion,"open"))) motion.addProperty("open",240);
                        }
                        next.add("motion",motion);
                        next.addProperty("workspaceRevision",1);
                        File backup = new File(plugin.getDataFolder(),"ui.workspace0." + System.currentTimeMillis() + ".json.bak");
                        Files.copy(file.toPath(),backup.toPath());
                        nextBytes = GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                        Files.write(file.toPath(),nextBytes);
                    }
                }
            }
            if (schema == 2 && !next.has("musicRevision")) {
                try (var in = plugin.getResource("ui.json")) {
                    if(in != null) {
                        JsonObject fresh=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject();
                        JsonObject templates=next.getAsJsonObject("templates");
                        if(templates==null) {templates=new JsonObject();next.add("templates",templates);}
                        JsonObject pages=templates.getAsJsonObject("pages");
                        if(pages==null) {pages=new JsonObject();templates.add("pages",pages);}
                        pages.add("music",fresh.getAsJsonObject("templates").getAsJsonObject("pages").get("music"));
                        var home=pages.getAsJsonArray("home-screen");
                        if(home!=null) {
                            boolean hasMusic=false;
                            for(var block:home) if(block.isJsonObject() && "music".equals(str(block.getAsJsonObject(),"type")))hasMusic=true;
                            if(!hasMusic){JsonObject b=new JsonObject();b.addProperty("type","music");b.addProperty("style","compact");home.add(b);}
                        }
                        if(!next.has("music"))next.add("music",fresh.get("music"));
                        JsonObject shell=next.getAsJsonObject("shell");
                        if(shell!=null && !shell.has("style"))shell.addProperty("style","etharia");
                        next.addProperty("musicRevision",1);
                        Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.music0."+System.currentTimeMillis()+".json.bak").toPath());
                        nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                        Files.write(file.toPath(),nextBytes);
                    }
                }
            }
            if(schema==2&&!next.has("releaseRevision")){
                JsonObject workspace=next.getAsJsonObject("workspace");
                if(workspace!=null && workspace.has("fields")){
                    JsonArray fields=workspace.getAsJsonArray("fields");
                    boolean present=false;
                    for(var field:fields)if("mcmmo".equals(field.getAsString()))present=true;
                    if(!present)fields.add("mcmmo");
                }
                next.addProperty("releaseRevision",1);
                nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.release0."+System.currentTimeMillis()+".json.bak").toPath());
                Files.write(file.toPath(),nextBytes);
            }
            if(schema==2&&!next.has("auditRevision")){
                JsonObject templates=next.getAsJsonObject("templates");
                if(templates==null){templates=new JsonObject();next.add("templates",templates);}
                JsonObject pages=templates.getAsJsonObject("pages");
                if(pages==null){pages=new JsonObject();templates.add("pages",pages);}
                if(!pages.has("admin-audit"))
                    pages.add("admin-audit",JsonParser.parseString("[{\"type\":\"heading\"},{\"type\":\"actions\",\"columns\":3},{\"type\":\"text\"}]"));
                next.addProperty("auditRevision",1);
                nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.audit0."+System.currentTimeMillis()+".json.bak").toPath());
                Files.write(file.toPath(),nextBytes);
            }
            if(schema==2&&!next.has("districtRevision")){
                JsonObject templates=next.getAsJsonObject("templates");
                if(templates==null){templates=new JsonObject();next.add("templates",templates);}
                JsonObject pages=templates.getAsJsonObject("pages");
                if(pages==null){pages=new JsonObject();templates.add("pages",pages);}
                if(!pages.has("admin-region"))pages.add("admin-region",JsonParser.parseString("[{\"type\":\"heading\"},{\"type\":\"district\"},{\"type\":\"actions\",\"columns\":2}]"));
                else {
                    JsonArray pageBlocks=pages.getAsJsonArray("admin-region");
                    boolean present=false;
                    for(var b:pageBlocks)if(b.isJsonObject()&&"district".equals(str(b.getAsJsonObject(),"type")))present=true;
                    if(!present){JsonObject b=new JsonObject();b.addProperty("type","district");pageBlocks.add(b);}
                }
                next.addProperty("districtRevision",1);
                nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.district0."+System.currentTimeMillis()+".json.bak").toPath());
                Files.write(file.toPath(),nextBytes);
            }
            if(schema==2&&!next.has("workspaceUiRevision")){
                JsonObject templates=next.getAsJsonObject("templates");
                if(templates==null){templates=new JsonObject();next.add("templates",templates);}
                JsonObject pages=templates.getAsJsonObject("pages");
                if(pages==null){pages=new JsonObject();templates.add("pages",pages);}
                try(var in=plugin.getResource("ui.json")){
                    var fresh=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("templates").getAsJsonObject("pages");
                    for(String id:List.of("insurance","checkin","aura"))pages.add(id,fresh.get(id));
                }
                next.addProperty("workspaceUiRevision",1);
                nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.workspace-ui."+System.currentTimeMillis()+".json.bak").toPath());
                Files.write(file.toPath(),nextBytes);
            }
            if(schema==2&&!next.has("interactionRevision")){
                JsonObject templates=next.getAsJsonObject("templates");
                if(templates==null){templates=new JsonObject();next.add("templates",templates);}
                JsonObject pages=templates.getAsJsonObject("pages");
                if(pages==null){pages=new JsonObject();templates.add("pages",pages);}
                try(var in=plugin.getResource("ui.json")){
                    var fresh=JsonParser.parseString(new String(in.readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("templates").getAsJsonObject("pages");
                    var original=JsonParser.parseString("[{\"type\":\"heading\"},{\"type\":\"district\"},{\"type\":\"actions\",\"columns\":2}]");
                    if(!pages.has("admin-region")||pages.get("admin-region").equals(original))pages.add("admin-region",fresh.get("admin-region"));
                    if(!pages.has("admin-grant-confirm"))pages.add("admin-grant-confirm",fresh.get("admin-grant-confirm"));
                }
                next.addProperty("interactionRevision",1);
                nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.interaction0."+System.currentTimeMillis()+".json.bak").toPath());
                Files.write(file.toPath(),nextBytes);
            }
            if(schema==2&&!next.has("transferRevision")){
                JsonObject templates=next.getAsJsonObject("templates");
                if(templates==null){templates=new JsonObject();next.add("templates",templates);}
                JsonObject pages=templates.getAsJsonObject("pages");
                if(pages==null){pages=new JsonObject();templates.add("pages",pages);}
                if(!pages.has("transfer-app"))
                    pages.add("transfer-app",JsonParser.parseString("[{\"type\":\"heading\"},{\"type\":\"actions\",\"columns\":1,\"style\":\"list\"}]"));
                next.addProperty("transferRevision",1);
                nextBytes=GSON.toJson(next).getBytes(StandardCharsets.UTF_8);
                Files.copy(file.toPath(),new File(plugin.getDataFolder(),"ui.transfer0."+System.currentTimeMillis()+".json.bak").toPath());
                Files.write(file.toPath(),nextBytes);
            }
            if (schema != 2 || nextBytes.length > MAX_DEFINITION)
                throw new IllegalArgumentException("unsupported UI schema or size: " + schema);
            String hash = sha256(nextBytes);
            var published = revisions.publish(hash, java.time.LocalDate.now());
            definitionBytes = nextBytes;
            definition = next;
            version = hash;
            revision = published.sequence();
            publicationDate = published.date().toString();
            return true;
        } catch (Exception ex) {
            plugin.getLogger().warning("读取 ui.json 失败，保留上次有效定义: " + ex);
            if (definitionBytes.length == 0) {
                try (var in = plugin.getResource("ui.json")) {
                    if (in != null) {
                        byte[] bundled = in.readAllBytes();
                        JsonObject fallback = JsonParser.parseString(new String(bundled, StandardCharsets.UTF_8)).getAsJsonObject();
                        String hash = sha256(bundled);
                        var published = revisions.publish(hash, java.time.LocalDate.now());
                        definition = fallback;
                        definitionBytes = bundled;
                        version = hash;
                        revision = published.sequence();
                        publicationDate = published.date().toString();
                    }
                } catch (Exception ignored) { }
            }
            return false;
        }
    }

    public JsonObject definition() {
        return definition;
    }

    private static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", hash[i]));
            return sb.toString();
        } catch (Throwable t) {
            return "0";
        }
    }

    private static String str(JsonObject o, String key) {
        try {
            return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String plain(String raw) {
        if (raw == null) return "";
        String colored = ColorUtil.colorize(raw);
        String stripped = ChatColor.stripColor(colored);
        return stripped == null ? "" : stripped.trim();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        appliedDefinitions.remove(id);definitionAckPlayers.remove(id);musicPlayers.remove(id); historyPlayers.remove(id); searchPlayers.remove(id); adminToastPlayers.remove(id); districtEditors.remove(id);workspaceUiPlayers.remove(id); searchTimes.remove(id);
        workspacePlayers.remove(id);
        hudPlayers.remove(id);
        hudStates.remove(id);
        modPlayers.remove(id);
        failedPlayers.remove(id);
        actionWindow.remove(id);
        modUpdateSent.remove(id);
    }
}
