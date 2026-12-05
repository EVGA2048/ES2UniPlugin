package com.etherstories.escore.managers;

import com.etherstories.escore.ES2UniPlugin;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 背包保险：整合包更新后的玩家资产恢复。
 */
public class InsuranceManager {

    public static final class Backup {
        public final long time;
        public final ItemStack[] contents;
        public final ItemStack[] armor;
        public final ItemStack offhand;

        public Backup(long time, ItemStack[] contents, ItemStack[] armor, ItemStack offhand) {
            this.time = time;
            this.contents = contents;
            this.armor = armor;
            this.offhand = offhand;
        }

        public String timeLabel() {
            return new SimpleDateFormat("MM-dd HH:mm").format(new Date(time));
        }

        public int itemCount() {
            int n = 0;
            if (contents != null) for (ItemStack i : contents) if (i != null && !i.getType().isAir()) n++;
            if (armor != null) for (ItemStack i : armor) if (i != null && !i.getType().isAir()) n++;
            if (offhand != null && !offhand.getType().isAir()) n++;
            return n;
        }

        public List<String> sampleNames(int max) {
            List<String> names = new ArrayList<>();
            if (contents != null) {
                for (ItemStack i : contents) {
                    if (i == null || i.getType().isAir()) continue;
                    names.add(i.getType().name() + "×" + i.getAmount());
                    if (names.size() >= max) return names;
                }
            }
            return names;
        }
    }

    public static final class Claim {
        public final String id;
        public final UUID player;
        public final String playerName;
        public final long createdAt;
        public String status; // PENDING, APPROVED, DENIED
        public int chosenBackupIndex = -1;
        public ItemStack[] settledItems;
        public boolean covered;
        public String coverKind = "none";
        public String coverPlace = "";

        Claim(String id, UUID player, String playerName, long createdAt, String status) {
            this.id = id;
            this.player = player;
            this.playerName = playerName;
            this.createdAt = createdAt;
            this.status = status;
        }
    }

    private final ES2UniPlugin plugin;
    private final File dataFile;
    private final Map<UUID, List<Backup>> histories = new LinkedHashMap<>();
    private final Map<String, Claim> claims = new LinkedHashMap<>();
    private final Map<UUID, DeathCover> lastDeath = new LinkedHashMap<>();
    private int nextClaimId = 1;
    private record Entitlement(long time, DeathCover cover, ItemStack[] items) {}
    private final Map<UUID,Entitlement> entitlements = new LinkedHashMap<>();
    private final Map<UUID,Long> lastPaid = new LinkedHashMap<>();
    private final Map<UUID,Backup> recoveryBackups=new LinkedHashMap<>();
    private final Map<UUID,Long> lastRestored=new LinkedHashMap<>();
    private final Map<UUID,Long> attemptWindow=new LinkedHashMap<>();
    private final Map<UUID,Integer> attempts=new LinkedHashMap<>();
    private final Map<UUID,Long> lastAlert=new LinkedHashMap<>();
    private String recoveryId="";
    private boolean recoveryOpen;
    private boolean recoveryClosed;
    private long recoveryPrepared;
    public String recoveryId(){return recoveryId;}
    public boolean recoveryOpen(){return recoveryOpen;}
    public String configureRecovery(String action,String id){
        if(!isEnabled())return "保险未启用";
        if(id==null||!id.matches("[A-Za-z0-9._-]{1,64}"))return "更新批次无效";
        if("prepare".equals(action)){
            if(!recoveryId.isBlank()&&!recoveryClosed)return "请先关闭当前恢复批次";
            if(id.equals(recoveryId))return "批次已存在";
            var previous=new LinkedHashMap<>(recoveryBackups);
            String oldId=recoveryId;long oldTime=recoveryPrepared;boolean oldClosed=recoveryClosed;
            recoveryBackups.clear();
            for(var e:histories.entrySet()){
                Backup b=e.getValue().stream().max(java.util.Comparator.comparingLong(v->v.time)).orElse(null);
                if(b!=null&&b.itemCount()>0&&b.time>lastRestored.getOrDefault(e.getKey(),0L))recoveryBackups.put(e.getKey(),b);
            }
            recoveryId=id;recoveryPrepared=System.currentTimeMillis();recoveryClosed=false;
            if(!saveDurable()){recoveryBackups.clear();recoveryBackups.putAll(previous);recoveryId=oldId;recoveryPrepared=oldTime;recoveryClosed=oldClosed;return "恢复批次保存失败";}
            return null;
        }
        if(!id.equals(recoveryId))return "恢复批次不存在";
        if("open".equals(action)&&recoveryClosed)return "恢复批次已关闭";
        if("open".equals(action)||"close".equals(action)){
            boolean old=recoveryOpen,oldClosed=recoveryClosed;recoveryOpen="open".equals(action);recoveryClosed=!recoveryOpen;
            if(!saveDurable()){recoveryOpen=old;recoveryClosed=oldClosed;return "恢复批次保存失败";}
            return null;
        }
        return "操作无效";
    }
    public long cooldownRemaining(UUID id) {
        long minutes=Math.max(1,plugin.getConfig().getLong("municipal.insurance.claim-cooldown-minutes",1440));
        return Math.max(0,lastPaid.getOrDefault(id,0L)+minutes*60000L-System.currentTimeMillis());
    }
    public String claimStatus(UUID id) {
        if(!isEnabled())return "保险未启用";
        long left=cooldownRemaining(id);
        if(left>0)return "冷却剩余 "+((left+59999)/60000)+" 分钟";
        if(!recoveryOpen)return "恢复服务未开放";
        Backup b=recoveryBackups.get(id);
        if(b==null)return "无更新前备份";
        if(b.time<=lastRestored.getOrDefault(id,0L))return "本份备份已恢复";
        return "可申请恢复 · "+b.timeLabel();
    }

    public record DeathCover(boolean covered, String kind, String place) {
        public String label() {
            if (!covered) return "不在保障范围";
            if ("transit".equals(kind)) return "车站内 · " + place;
            if ("territory".equals(kind)) return "公开领地 · " + place;
            return place;
        }
    }

    public InsuranceManager(ES2UniPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "insurance.yml");
        load();
        startAutoBackup();
    }

    public boolean isEnabled() {
        return plugin.getConfig().getBoolean("municipal.insurance.enabled", true);
    }

    public int historySize() {
        return plugin.getConfig().getInt("municipal.insurance.history-size", 5);
    }

    public double compensation() {
        return plugin.getConfig().getDouble("municipal.insurance.compensation", 10000);
    }

    public List<Backup> getHistory(UUID uuid) {
        return histories.getOrDefault(uuid, List.of());
    }

    /** 最新一次（兼容旧 GUI） */
    public boolean hasRecoveryPreview(UUID uuid){return recoveryBackups.containsKey(uuid)&&!recoveryClosed;}
    public Backup recoveryPreview(UUID uuid){
        Backup pinned=recoveryBackups.get(uuid);
        return pinned!=null&&!recoveryClosed?pinned:getBackup(uuid);
    }
    public Backup getBackup(UUID uuid) {
        List<Backup> list = histories.get(uuid);
        if (list == null || list.isEmpty()) return null;
        return list.get(list.size() - 1);
    }

    public List<Claim> pendingClaims() {
        List<Claim> out = new ArrayList<>();
        for (Claim c : claims.values()) {
            if ("PENDING".equals(c.status)) out.add(c);
        }
        return out;
    }

    public Claim getClaim(String id) { return claims.get(id); }

    public DeathCover lastDeath(UUID uuid) {
        return lastDeath.get(uuid);
    }

    public DeathCover inspect(org.bukkit.Location loc) {
        if (loc == null) return new DeathCover(false, "none", "");
        if (plugin.getConfigManager().isTransitEnabled()
                && plugin.getConfig().getBoolean("municipal.insurance.cover-transit", true)
                && plugin.getTransitManager() != null) {
            var s = plugin.getTransitManager().stationAt(loc);
            if (s != null) {
                String n = s.displayName() == null || s.displayName().isBlank() ? s.id() : s.displayName();
                return new DeathCover(true, "transit", n);
            }
        }
        if (plugin.getConfig().getBoolean("municipal.insurance.cover-territory", true)
                && plugin.getRegionManager() != null && loc.getWorld() != null) {
            var r = plugin.getRegionManager().getLocation(
                    loc.getWorld().getName(), loc.getBlockX(), loc.getBlockZ());
            if (r.territory() != null && r.territory().visible()) {
                return new DeathCover(true, "territory", r.territory().name());
            }
        }
        return new DeathCover(false, "none", "");
    }

    public void backup(Player player) {
        backup(player, false);
    }

    public void backup(Player player, boolean force) {
        if (!isEnabled()) return;
        Backup pinned=recoveryBackups.get(player.getUniqueId());
        if(!recoveryClosed && !recoveryId.isBlank() && pinned!=null && pinned.time>lastRestored.getOrDefault(player.getUniqueId(),0L))return;
        PlayerInventory inv = player.getInventory();
        ItemStack[] storage = cloneArr(inv.getStorageContents());
        ItemStack[] armor = cloneArr(inv.getArmorContents());
        ItemStack off = inv.getItemInOffHand() == null ? null : inv.getItemInOffHand().clone();
        Backup b = new Backup(System.currentTimeMillis(), storage, armor, off);
        if (b.itemCount() == 0) return;

        List<Backup> list = histories.computeIfAbsent(player.getUniqueId(), k -> new ArrayList<>());
        if (!force && !list.isEmpty()) {
            Backup last = list.get(list.size() - 1);
            if (System.currentTimeMillis() - last.time < 120_000L) return;
            if (b.itemCount() < Math.max(1, (int) (last.itemCount() * 0.4))) return;
        }
        list.add(b);
        while (list.size() > historySize()) list.remove(0);
        save();
    }

    public String requestClaim(Player player) {
        UUID id=player.getUniqueId();
        long now=System.currentTimeMillis();
        long start=attemptWindow.getOrDefault(id,0L);
        if(now-start>=300000L){attemptWindow.put(id,now);attempts.put(id,0);}
        int count=attempts.merge(id,1,Integer::sum);
        boolean frequent=count>=3 || cooldownRemaining(id)>0;
        audit(player,"INSURANCE_REQUEST","batch="+recoveryId+" attempts="+count);
        notifyAdmins(player,"保险申请 · "+player.getName()+" · "+recoveryId,false);
        if(frequent){
            audit(player,"INSURANCE_FREQUENT","batch="+recoveryId+" attempts="+count+" cooldown="+cooldownRemaining(id));
            if(now-lastAlert.getOrDefault(id,0L)>=60000L){
                lastAlert.put(id,now);
                notifyAdmins(player,"频繁保险申请 · "+player.getName()+" · "+count+" 次",true);
            }
        }
        String error=restoreUpgrade(player);
        audit(player,error==null?"INSURANCE_RESTORED":"INSURANCE_RESULT",
                "batch="+recoveryId+" result="+(error==null?"SUCCESS":error));
        if(error==null)notifyAdmins(player,"保险恢复完成 · "+player.getName()+" · "+recoveryId,false);
        return error;
    }

    private void audit(Player player,String action,String detail){
        if(plugin.getAuditLogManager()!=null)plugin.getAuditLogManager().logRequired(player,action,detail);
        else plugin.getLogger().info(action+" "+player.getUniqueId()+" "+detail);
    }
    private void notifyAdmins(Player actor,String text,boolean warning){
        for(Player admin:Bukkit.getOnlinePlayers()){
            if(admin.getUniqueId().equals(actor.getUniqueId())||!admin.hasPermission("es2uni.admin"))continue;
            var bridge=plugin.getClientUiBridge();
            if(bridge==null||!bridge.adminNotice(admin,warning?"保险异常申请":"保险",text))
                admin.sendMessage(com.etherstories.escore.utils.ColorUtil.colorize("&8[保险] &f"+text));
        }
    }
    private boolean isAccessItem(ItemStack item){
        return item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(
                new org.bukkit.NamespacedKey(plugin,"ecos_terminal"),org.bukkit.persistence.PersistentDataType.BYTE);
    }
    private String restoreUpgrade(Player player){
        UUID id=player.getUniqueId();
        if(!isEnabled())return "保险未启用";
        if(cooldownRemaining(id)>0)return claimStatus(id);
        if(!recoveryOpen)return "恢复服务未开放";
        Backup b=recoveryBackups.get(id);
        if(b==null)return "无更新前备份";
        if(b.time<=lastRestored.getOrDefault(id,0L))return "本份备份已恢复";
        if(player.isDead())return "请在重生后恢复";
        // Never overwrite valuable post-update items. The ECOS terminal is a replaceable access item.
        for(ItemStack i:player.getInventory().getContents())
            if(i!=null&&!i.getType().isAir()&&!isAccessItem(i))return "当前背包含有物品，请先联系管理员";
        long now=System.currentTimeMillis();
        Long oldPaid=lastPaid.put(id,now),oldRestored=lastRestored.put(id,b.time);
        String claimId=String.valueOf(nextClaimId++);
        Claim c=new Claim(claimId,id,player.getName(),now,"RESTORING");
        c.coverKind="upgrade";c.coverPlace=recoveryId;c.covered=true;
        var settled=new ArrayList<ItemStack>();for(ItemStack item:b.contents)if(item!=null)settled.add(item.clone());for(ItemStack item:b.armor)if(item!=null)settled.add(item.clone());if(b.offhand!=null)settled.add(b.offhand.clone());c.settledItems=settled.toArray(ItemStack[]::new);
        claims.put(claimId,c);
        if(!saveDurable()){
            claims.remove(claimId);
            if(oldPaid==null)lastPaid.remove(id);else lastPaid.put(id,oldPaid);
            if(oldRestored==null)lastRestored.remove(id);else lastRestored.put(id,oldRestored);
            return "恢复记录保存失败";
        }
        try {
            restore(player,b);
            player.saveData();
            c.status="APPROVED";
        }catch(RuntimeException ex){
            c.status="REVIEW_REQUIRED";saveDurable();
            audit(player,"INSURANCE_REVIEW","claim="+claimId+" restore failed");
            return "恢复未完成，请联系管理员";
        }
        double amount=compensation();
        String payout=amount>0?plugin.getVaultHook().deposit(player,amount):null;
        if(payout!=null)c.status="PAYOUT_REQUIRED";
        if(!saveDurable())return "物品已恢复，结算记录待核对";
        audit(player,"INSURANCE_SETTLEMENT","claim="+claimId+" snapshot="+b.time+" items="+b.itemCount()+" payout="+(payout==null?amount:payout));
        return payout==null?null:"物品已恢复，货币赔付未完成";
    }

    /** 管理批准：backupIndex 为历史列表下标；-1 = 最新。 */
    public String approve(Player admin, String claimId, int backupIndex) {
        if (!admin.hasPermission("es2uni.admin")) return "无权";
        Claim c = claims.get(claimId);
        if (c == null) return "申请不存在";
        if (!"PENDING".equals(c.status)) return "申请已处理";

        List<Backup> hist = histories.get(c.player);
        if (hist == null || hist.isEmpty()) return "备份已丢失";
        int idx = backupIndex < 0 ? hist.size() - 1 : backupIndex;
        if (idx < 0 || idx >= hist.size()) return "备份序号无效";

        Player target = Bukkit.getPlayer(c.player);
        if (target == null || !target.isOnline()) return "玩家不在线，无法恢复";

        Backup b = hist.get(idx);
        if(b.time<=lastRestored.getOrDefault(c.player,0L))return "本份备份已恢复";
        restore(target, b);
        lastRestored.put(c.player,b.time);
        lastPaid.put(c.player,System.currentTimeMillis());
        audit(admin,"INSURANCE_LEGACY_RESTORE","claim="+claimId+" player="+c.player+" snapshot="+b.time);
        double pay = compensation();
        if (pay > 0 && plugin.getVaultHook().isEnabled()) {
            plugin.getVaultHook().deposit(target, pay);
        }
        c.status = "APPROVED";
        c.chosenBackupIndex = idx;
        save();
        target.sendMessage(com.etherstories.escore.utils.ColorUtil.colorize(
                "&8[保险] &a理赔通过：已恢复备份 &f" + b.timeLabel()
                        + " &a并赔偿 &e" + plugin.getVaultHook().format(pay)));
        return null;
    }

    public String deny(Player admin, String claimId) {
        if (!admin.hasPermission("es2uni.admin")) return "无权";
        Claim c = claims.get(claimId);
        if (c == null) return "申请不存在";
        if (!"PENDING".equals(c.status)) return "申请已处理";
        c.status = "DENIED";
        save();
        Player target = Bukkit.getPlayer(c.player);
        if (target != null && target.isOnline()) {
            target.sendMessage(com.etherstories.escore.utils.ColorUtil.colorize(
                    "&8[保险] &c管理员拒绝了你的背包理赔申请 #" + claimId));
        }
        return null;
    }

    private void restore(Player player, Backup b) {
        PlayerInventory inv = player.getInventory();
        inv.clear();
        if (b.contents != null) inv.setStorageContents(cloneArr(b.contents));
        if (b.armor != null) inv.setArmorContents(cloneArr(b.armor));
        inv.setItemInOffHand(b.offhand == null ? null : b.offhand.clone());
        player.updateInventory();
    }

    private ItemStack[] cloneArr(ItemStack[] src) {
        if (src == null) return new ItemStack[0];
        ItemStack[] out = new ItemStack[src.length];
        for (int i = 0; i < src.length; i++) out[i] = src[i] == null ? null : src[i].clone();
        return out;
    }

    private void startAutoBackup() {
        long ticks = plugin.getConfig().getLong("municipal.insurance.auto-backup-minutes", 10) * 60L * 20L;
        if (ticks < 20L * 60) ticks = 20L * 60;
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!isEnabled()) return;
            for (Player p : Bukkit.getOnlinePlayers()) {
                try { backup(p); } catch (Exception ignored) {}
            }
        }, ticks, ticks);
    }

    private void load() {
        histories.clear();
        claims.clear(); entitlements.clear(); lastPaid.clear();
        if (!dataFile.exists()) return;
        FileConfiguration cfg = YamlConfiguration.loadConfiguration(dataFile);
        nextClaimId = cfg.getInt("next-claim-id", 1);
        recoveryId=cfg.getString("recovery.id","");
        recoveryOpen=cfg.getBoolean("recovery.open",false);recoveryClosed=cfg.getBoolean("recovery.closed",false);
        recoveryPrepared=cfg.getLong("recovery.prepared",0);
        ConfigurationSection frozen=cfg.getConfigurationSection("recovery.backups");
        if(frozen!=null)for(String key:frozen.getKeys(false))try{
            var entry=frozen.getConfigurationSection(key);
            if(entry!=null)recoveryBackups.put(UUID.fromString(key),readBackup(entry));
        }catch(RuntimeException ex){plugin.getLogger().warning("恢复备份读取失败: "+key);}
        ConfigurationSection restored=cfg.getConfigurationSection("last-restored");
        if(restored!=null)for(String key:restored.getKeys(false))try{lastRestored.put(UUID.fromString(key),restored.getLong(key));}catch(IllegalArgumentException ignored){}

        ConfigurationSection paid=cfg.getConfigurationSection("last-paid");
        if(paid!=null)for(String key:paid.getKeys(false))try{lastPaid.put(UUID.fromString(key),paid.getLong(key));}catch(IllegalArgumentException ignored){}
        ConfigurationSection rights=cfg.getConfigurationSection("entitlements");
        if(rights!=null)for(String key:rights.getKeys(false))try{
            ConfigurationSection r=rights.getConfigurationSection(key);
            if(r==null)continue;
            var items=castItemList(r.getList("items")).stream().filter(java.util.Objects::nonNull).toArray(ItemStack[]::new);
            if(items.length>0)entitlements.put(UUID.fromString(key),new Entitlement(r.getLong("time"),new DeathCover(true,r.getString("kind","none"),r.getString("place","")),items));
        }catch(RuntimeException ignored){}


        // 新格式 histories.<uuid>.<i>
        ConfigurationSection hs = cfg.getConfigurationSection("histories");
        if (hs != null) {
            for (String key : hs.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    ConfigurationSection playerSec = hs.getConfigurationSection(key);
                    if (playerSec == null) continue;
                    List<Backup> list = new ArrayList<>();
                    for (String idx : playerSec.getKeys(false)) {
                        ConfigurationSection s = playerSec.getConfigurationSection(idx);
                        if (s == null) continue;
                        list.add(readBackup(s));
                    }
                    if (!list.isEmpty()) histories.put(uuid, list);
                } catch (Exception ex) {
                    plugin.getLogger().warning("insurance histories 跳过 " + key);
                }
            }
        }

        // 旧格式 backups.<uuid> 单份 → 迁入 histories
        ConfigurationSection bs = cfg.getConfigurationSection("backups");
        if (bs != null) {
            for (String key : bs.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    if (histories.containsKey(uuid)) continue;
                    ConfigurationSection s = bs.getConfigurationSection(key);
                    if (s == null) continue;
                    List<Backup> list = new ArrayList<>();
                    list.add(readBackup(s));
                    histories.put(uuid, list);
                } catch (Exception ignored) {}
            }
        }

        ConfigurationSection cs = cfg.getConfigurationSection("claims");
        if (cs != null) {
            for (String id : cs.getKeys(false)) {
                ConfigurationSection s = cs.getConfigurationSection(id);
                if (s == null) continue;
                try {
                    Claim c = new Claim(id, UUID.fromString(s.getString("player")),
                            s.getString("name", "?"), s.getLong("created", 0L),
                            s.getString("status", "PENDING"));
                    c.chosenBackupIndex = s.getInt("chosen-backup", -1);
                    c.covered = s.getBoolean("covered", false);
                    c.coverKind = s.getString("cover-kind", "none");
                    c.coverPlace = s.getString("cover-place", "");
                    c.settledItems=castItemList(s.getList("settled-items")).toArray(ItemStack[]::new);
                    claims.put(id, c);
                    try {
                        int n = Integer.parseInt(id);
                        if (n >= nextClaimId) nextClaimId = n + 1;
                    } catch (NumberFormatException ignored) {}
                } catch (Exception ignored) {}
            }
        }
    }

    private Backup readBackup(ConfigurationSection s) {
        List<ItemStack> storage = castItemList(s.getList("storage"));
        List<ItemStack> armor = castItemList(s.getList("armor"));
        return new Backup(s.getLong("time", 0L), listToArr(storage, 36),
                listToArr(armor, 4), s.getItemStack("offhand"));
    }

    private List<ItemStack> castItemList(List<?> raw) {
        List<ItemStack> out = new ArrayList<>();
        if (raw == null) return out;
        for (Object o : raw) out.add(o instanceof ItemStack is ? is : null);
        return out;
    }

    private ItemStack[] listToArr(List<ItemStack> list, int size) {
        ItemStack[] arr = new ItemStack[size];
        if (list == null) return arr;
        for (int i = 0; i < Math.min(size, list.size()); i++) arr[i] = list.get(i);
        return arr;
    }

    public void save() { saveDurable(); }

    private boolean saveDurable() {
        FileConfiguration cfg = new YamlConfiguration();
        cfg.set("next-claim-id", nextClaimId);
        cfg.set("recovery.id",recoveryId);cfg.set("recovery.open",recoveryOpen);cfg.set("recovery.closed",recoveryClosed);cfg.set("recovery.prepared",recoveryPrepared);
        for(var e:lastRestored.entrySet())cfg.set("last-restored."+e.getKey(),e.getValue());
        for(var e:recoveryBackups.entrySet()){
            String key="recovery.backups."+e.getKey()+".";
            Backup b=e.getValue();
            cfg.set(key+"time",b.time);cfg.set(key+"storage",java.util.Arrays.asList(b.contents));
            cfg.set(key+"armor",java.util.Arrays.asList(b.armor));cfg.set(key+"offhand",b.offhand);
        }
        for(var e:lastPaid.entrySet())cfg.set("last-paid."+e.getKey(),e.getValue());
        for(var e:entitlements.entrySet()){
            String key="entitlements."+e.getKey()+".";
            cfg.set(key+"time",e.getValue().time());cfg.set(key+"kind",e.getValue().cover().kind());
            cfg.set(key+"place",e.getValue().cover().place());cfg.set(key+"items",java.util.Arrays.asList(e.getValue().items()));
        }
        for (Map.Entry<UUID, List<Backup>> e : histories.entrySet()) {
            List<Backup> list = e.getValue();
            for (int i = 0; i < list.size(); i++) {
                Backup b = list.get(i);
                String p = "histories." + e.getKey() + "." + i + ".";
                cfg.set(p + "time", b.time);
                cfg.set(p + "storage", java.util.Arrays.asList(b.contents));
                cfg.set(p + "armor", java.util.Arrays.asList(b.armor));
                cfg.set(p + "offhand", b.offhand);
            }
        }
        for (Claim c : claims.values()) {
            String p = "claims." + c.id + ".";
            cfg.set(p + "player", c.player.toString());
            cfg.set(p + "name", c.playerName);
            cfg.set(p + "created", c.createdAt);
            cfg.set(p + "status", c.status);
            cfg.set(p + "chosen-backup", c.chosenBackupIndex);
            cfg.set(p + "covered", c.covered);
            cfg.set(p + "cover-kind", c.coverKind);
            cfg.set(p + "cover-place", c.coverPlace);
            if(c.settledItems!=null)cfg.set(p+"settled-items",java.util.Arrays.asList(c.settledItems));
        }
        try {
            File temp=new File(dataFile.getParentFile(),"insurance.yml.tmp");
            cfg.save(temp);
            try {java.nio.file.Files.move(temp.toPath(),dataFile.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
            catch(java.nio.file.AtomicMoveNotSupportedException ex){java.nio.file.Files.move(temp.toPath(),dataFile.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
            return true;
        }catch(IOException ex){plugin.getLogger().severe("保险数据保存失败: "+ex.getMessage());return false;}
    }
}
