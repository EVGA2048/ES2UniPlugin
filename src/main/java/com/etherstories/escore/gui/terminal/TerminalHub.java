package com.etherstories.escore.gui.terminal;

import com.etherstories.escore.ES2UniPlugin;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.Bukkit;
import java.util.ArrayList;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class TerminalHub {
    private final ES2UniPlugin plugin;
    private final Map<String, TerminalPage> pages = new LinkedHashMap<>();
    private final Map<String, TerminalAction> actions = new LinkedHashMap<>();
    private final Map<UUID, TerminalSession> sessions = new ConcurrentHashMap<>();
    private TerminalView view = (player, session) -> {};

    public TerminalHub(ES2UniPlugin plugin) {
        this.plugin = plugin;
    }

    public void installDefaults() {
        BuiltinPages.register(this, plugin);
        ListPages.register(this, plugin);
        ChestlessPages.register(this, plugin);
        BuiltinActions.register(this, plugin);
        ListPages.registerActions(this, plugin);
        ChestlessPages.registerActions(this, plugin);
        TerminalView fallback;
        if (plugin.getConfig().getBoolean("terminal.inventory-ui", true)) {
            InventoryTerminalView inv = new InventoryTerminalView(plugin);
            fallback = inv;
            plugin.getServer().getPluginManager().registerEvents(inv, plugin);
        } else {
            fallback = new BookTerminalView(plugin);
        }
        ClientUiBridge bridge = plugin.getClientUiBridge();
        setView(bridge == null ? fallback : new HybridTerminalView(fallback, bridge));
    }

    public ES2UniPlugin plugin() { return plugin; }

    public void setView(TerminalView view) {
        if (view != null) this.view = view;
    }

    public TerminalView view() { return view; }

    public void registerPage(TerminalPage page) {
        pages.put(page.id(), page);
    }

    public void registerAction(String id, TerminalAction action) {
        actions.put(id, action);
    }

    public TerminalPage page(String id) {
        return id == null ? null : pages.get(canonical(id));
    }

    public static String canonical(String id) {
        if (id == null) return null;
        return switch (id) {
            case "overview" -> "home-screen";
            case "social" -> "contacts-app";
            case "travel" -> "navigation-app";
            case "city" -> "services-app";
            case "play" -> "music-app";
            default -> id;
        };
    }

    private boolean accessible(Player player, String id) {
        TerminalPage p = page(id);
        if (id == null || p == null || featurePageDisabled(id) || !p.visible(player)) return false;
        if (id.startsWith("admin-") || id.equals("admin") || id.equals("kit-edit")
                || id.equals("estate-mine-admin") || id.equals("skillshop-admin")
                || List.of("transit-admin","transit-station","transit-edges","transit-types",
                "transit-type-edit","transit-announce","transit-claims","transit-riders").contains(id))
            return player.hasPermission("es2uni.admin");
        return true;
    }

    public void launch(Player player) {
        if(plugin.getAnvilInputGUI().isInInput(player))plugin.getAnvilInputGUI().discard(player);
        TerminalSession session = sessions.computeIfAbsent(player.getUniqueId(), id -> new TerminalSession());
        session.reset("home-screen");
        open(player);
    }

    public void back(Player player) {
        TerminalSession session = sessions.get(player.getUniqueId());
        if (session == null) return;
        while (session.pop()) {
            if (accessible(player, session.pageId())) {
                view.refresh(player, session);
                return;
            }
        }
        session.reset("home-screen");
        view.refresh(player, session);
    }

    public void returnTo(Player player, String requested) {
        TerminalSession session = sessions.get(player.getUniqueId());
        String target = canonical(requested);
        if (session == null) return;
        if (target != null && accessible(player,target)) {
            if (target.equals(session.pageId())) { view.refresh(player,session); return; }
            if (session.trail().contains(target)) {
                while (session.pop() && !target.equals(session.pageId())) { }
                view.refresh(player,session);
                return;
            }
        }
        back(player);
    }

    public List<TerminalPage> visiblePages(Player player) {
        return pages.values().stream()
                .filter(p -> !featurePageDisabled(p.id()) && p.listed(player))
                .toList();
    }

    // Client bookmarks are separate from the seven-slot legacy navigation.
    public List<TerminalPage> bookmarkPages(Player player) {
        List<TerminalPage> out = new ArrayList<>();
        for (String id : List.of("home-screen", "inbox", "contacts-app", "navigation-app", "transfer-app",
                "wallet-app", "property-app", "services-app", "music", "rewards-app",
                "equipment-app", "discovery-app", "link-app", "account", "admin", "admin-audit")) {
            if ("link-app".equals(id) && !Bukkit.getPluginManager().isPluginEnabled("ESLink")) continue;
            if (accessible(player,id)) out.add(page(id));
        }
        return out;
    }

    /** 房产 / 酒店 / 轨道交通关闭时，对应终端页整体不可进入。 */
    private boolean featurePageDisabled(String pageId) {
        if (pageId == null) return false;
        if (pageId.equals("estate") || pageId.startsWith("estate-"))
            return !plugin.getConfigManager().isEstateEnabled();
        if (pageId.equals("hotel") || pageId.startsWith("hotel-"))
            return !plugin.getConfigManager().isHotelEnabled();
        if (pageId.startsWith("transit-"))
            return !plugin.getConfigManager().isTransitEnabled();
        return false;
    }

    private boolean featureActionDisabled(String actionId) {
        if (actionId == null) return false;
        if (actionId.startsWith("estate.")) return !plugin.getConfigManager().isEstateEnabled();
        if (actionId.startsWith("hotel.") || actionId.startsWith("room."))
            return !plugin.getConfigManager().isHotelEnabled();
        if (actionId.equals("muni.transit")) return !plugin.getConfigManager().isTransitEnabled();
        if (actionId.startsWith("tvm.") || actionId.startsWith("office.")
                || actionId.startsWith("adjust.") || actionId.startsWith("ticket.")
                || actionId.startsWith("map.") || actionId.startsWith("tad.")
                || actionId.startsWith("st.") || actionId.startsWith("edge.")
                || actionId.startsWith("ty.") || actionId.startsWith("an.")
                || actionId.startsWith("tc.") || actionId.startsWith("tr."))
            return !plugin.getConfigManager().isTransitEnabled();
        return false;
    }

    public Collection<TerminalPage> pages() { return pages.values(); }

    public TerminalSession session(Player player) {
        return sessions.get(player.getUniqueId());
    }

    public void open(Player player) {
        open(player, null);
    }

    public void open(Player player, String pageId) {
        TerminalSession session = sessions.computeIfAbsent(player.getUniqueId(), id -> new TerminalSession());
        pageId = canonical(pageId);
        if (pageId != null && accessible(player,pageId)) {
            if (session.pageId() == null) session.reset("home-screen");
            String cur = session.pageId();
            if (cur != null && !cur.equals(pageId)) {
                TerminalPage prev = page(cur);
                if (prev != null && prev.listed(player)) session.put("from", cur);
            }
            session.navigate(pageId);
        }
        if (!accessible(player,session.pageId())) session.reset("home-screen");
        view.open(player, session);
        try {
            if (plugin.getNewbieGuideManager() != null)
                plugin.getNewbieGuideManager().mark(player.getUniqueId(),
                        com.etherstories.escore.managers.NewbieGuideManager.Step.OPEN_TERMINAL);
        } catch (Throwable ignored) {}
    }

    public void refresh(Player player) {
        TerminalSession session = sessions.get(player.getUniqueId());
        if (session == null) open(player);
        else if (!accessible(player,session.pageId())) launch(player);
        else view.refresh(player, session);
    }

    public void close(Player player) {
        boolean had = sessions.remove(player.getUniqueId()) != null;
        if (had && player.isOnline()) view.close(player);
    }

    /** 隐藏指令 /ecos _t <actionId> [raw] */
    public void click(Player player, String actionId, String raw) {
        if (actionId == null || actionId.isBlank() || actionId.equals("info")) return;
        TerminalSession session = sessions.get(player.getUniqueId());
        if (session == null) {
            open(player);
            session = sessions.get(player.getUniqueId());
            if (session == null) return;
        }
        if (actionId.startsWith("tab:") || actionId.startsWith("tab.")) {
            String id = canonical(actionId.substring(4).toLowerCase(java.util.Locale.ROOT));
            TerminalPage destination = page(id);
            if (!accessible(player,id) || destination == null || (!destination.listed(player) && bookmarkPages(player).stream().noneMatch(p -> p.id().equals(id)))) return;
            if (id.equals(session.pageId())) return;
            session.reset(id);
            playClick(player);
            view.refresh(player, session);
            return;
        }
        if ("nav.back".equals(actionId) || "list.back".equals(actionId)) {
            playClick(player);
            back(player);
            return;
        }
        if (actionId.startsWith("app:")) {
            String id = actionId.substring(4);
            if (!allowed(player,session,actionId) || !accessible(player,id)) return;
            playClick(player);
            open(player,id);
            return;
        }
        if (!allowed(player, session, actionId)) return;
        TerminalAction action = actions.get(actionId);
        if (action == null) return;
        playClick(player);
        action.run(player, session, raw == null ? "" : raw);
    }

    private boolean allowed(Player player, TerminalSession session, String actionId) {
        if (featureActionDisabled(actionId)) return false;
        if (actionId.equals("close") || actionId.equals("head")) return true;
        TerminalPage page = page(session.pageId());
        if (page == null || !accessible(player,session.pageId())) return false;
        for (TerminalButton button : page.buttons(player, session)) {
            if (button.id().equals(actionId)) return true;
        }
        return false;
    }

    private String firstVisible(Player player) {
        for (TerminalPage page : pages.values()) {
            if (accessible(player,page.id()) && page.listed(player)) return page.id();
        }
        return null;
    }

    public void playClick(Player player) {
        try {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.2f);
        } catch (Throwable ignored) {}
    }
}
