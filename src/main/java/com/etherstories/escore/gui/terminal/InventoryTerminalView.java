package com.etherstories.escore.gui.terminal;

import com.etherstories.escore.ES2UniPlugin;
import com.etherstories.escore.gui.EcosStyle;
import com.etherstories.escore.utils.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 现代箱子式终端：顶栏切页、四行图标按钮、底部翻页。
 * 与书页共用 {@link TerminalHub} 的页面与动作，只是换了呈现。
 */
public final class InventoryTerminalView implements TerminalView, Listener {

    private static final int SIZE = 54;
    private static final int HEADER_SLOT = 7;
    private static final int CLOSE_SLOT = 8;
    private static final int PREV_SLOT = 45;
    private static final int INFO_SLOT = 49;
    private static final int NEXT_SLOT = 53;
    private static final int CONTENT_FROM = 9;
    private static final int CONTENT_TO = 44; // inclusive
    private static final int PAGE_SIZE = CONTENT_TO - CONTENT_FROM + 1;

    private final ES2UniPlugin plugin;

    public InventoryTerminalView(ES2UniPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void open(Player player, TerminalSession session) {
        TerminalHolder holder = new TerminalHolder(player.getUniqueId());
        String title = title(session);
        Inventory inv = Bukkit.createInventory(holder, SIZE, title);
        holder.inv = inv;
        render(player, session, holder);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            try {
                player.openInventory(inv);
            } catch (Throwable t) {
                plugin.getLogger().warning("打开终端界面失败，改聊天: " + t);
                new ChatTerminalView(plugin).open(player, session);
            }
        });
    }

    @Override
    public void refresh(Player player, TerminalSession session) {
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getHolder() instanceof TerminalHolder holder
                && holder.owner.equals(player.getUniqueId())) {
            holder.clicks.clear();
            render(player, session, holder);
            player.updateInventory();
        } else {
            open(player, session);
        }
    }

    @Override
    public void close(Player player) {
        if (player.isOnline()) {
            try { player.closeInventory(); } catch (Throwable ignored) {}
        }
    }

    private String title(TerminalSession session) {
        TerminalPage page = plugin.getTerminalHub().page(session.pageId());
        String label = page == null ? "终端" : page.label();
        return ColorUtil.colorize("&8ECOS &7· &f" + label);
    }

    private void render(Player player, TerminalSession session, TerminalHolder holder) {
        Inventory inv = holder.inv;
        holder.pageId = session.pageId();
        for (int i = 0; i < SIZE; i++) inv.setItem(i, chrome());

        TerminalHub hub = plugin.getTerminalHub();
        TerminalPage page = hub.page(session.pageId());
        String pageId = session.pageId() == null ? "" : session.pageId();

        // 切页重置分页
        String marker = "ui-for";
        if (!pageId.equals(session.get(marker))) {
            session.put(marker, pageId);
            session.put("ui-page", "0");
        }
        List<TerminalButton> buttons = page == null ? List.of() : page.buttons(player, session);
        int totalPages = Math.max(1, (buttons.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int pageIdx = Math.max(0, Math.min(totalPages - 1, parseInt(session.get("ui-page"))));
        session.put("ui-page", String.valueOf(pageIdx));

        // 顶栏：页面标签
        List<TerminalPage> tabs = hub.visiblePages(player);
        for (int i = 0; i < tabs.size() && i < 7; i++) {
            TerminalPage tab = tabs.get(i);
            boolean on = tab.id().equals(pageId);
            List<String> lore = new ArrayList<>();
            if (tab.hint() != null && !tab.hint().isBlank()) lore.add("&7" + tab.hint());
            lore.add(on ? "&8当前页面" : "&8点击切换");
            inv.setItem(i, item(on ? Material.CYAN_DYE : Material.GRAY_DYE,
                    (on ? "&b" : "&7") + tab.label(), lore, on));
            holder.clicks.put(i, new Click("tab:" + tab.id(), ""));
        }

        // 页眉信息
        List<String> headerLore = new ArrayList<>();
        if (page != null) {
            for (String line : page.header(player, session)) {
                String plain = ChatColor.stripColor(ColorUtil.colorize(line));
                headerLore.add(plain == null || plain.isBlank() ? " " : "&7" + plain);
            }
            if (headerLore.isEmpty() && page.hint() != null && !page.hint().isBlank())
                headerLore.add("&7" + page.hint());
        }
        if (headerLore.isEmpty()) headerLore.add("&8ECOS Terminal");
        headerLore.add("&8────────────");
        headerLore.add("&8共 " + buttons.size() + " 项");
        inv.setItem(HEADER_SLOT, item(Material.BOOK,
                "&8ECOS &7· &f" + (page == null ? "?" : page.label()), headerLore, false));
        inv.setItem(CLOSE_SLOT, item(Material.BARRIER, "&c关闭", List.of("&8结束本次终端会话"), false));
        holder.clicks.put(CLOSE_SLOT, new Click("ui:close", ""));

        // 内容区
        int from = pageIdx * PAGE_SIZE;
        int to = Math.min(buttons.size(), from + PAGE_SIZE);
        for (int i = from; i < to; i++) {
            TerminalButton button = buttons.get(i);
            int slot = CONTENT_FROM + (i - from);
            List<String> lore = new ArrayList<>();
            if (button.hover() != null && !button.hover().isBlank()) {
                String plain = ChatColor.stripColor(ColorUtil.colorize(button.hover()));
                if (plain != null && !plain.isBlank()) lore.add("&7" + plain);
            }
            if (!lore.isEmpty()) lore.add(" ");
            if(!"info".equals(button.id()))lore.add("&8点击执行");
            inv.setItem(slot, item(icon(button.id()), brighten(button.label()), lore, false));
            if(!"info".equals(button.id()))holder.clicks.put(slot, new Click(button.id(), button.raw()));
        }

        // 翻页 / 页码
        if (totalPages > 1) {
            if (pageIdx > 0) {
                inv.setItem(PREV_SLOT, item(Material.ARROW, "&b上一页",
                        List.of("&7第 " + pageIdx + " / " + totalPages + " 页"), false));
                holder.clicks.put(PREV_SLOT, new Click("ui:prev", ""));
            }
            if (pageIdx < totalPages - 1) {
                inv.setItem(NEXT_SLOT, item(Material.SPECTRAL_ARROW, "&b下一页",
                        List.of("&7第 " + (pageIdx + 2) + " / " + totalPages + " 页"), false));
                holder.clicks.put(NEXT_SLOT, new Click("ui:next", ""));
            }
            inv.setItem(INFO_SLOT, item(Material.PAPER,
                    "&8" + (pageIdx + 1) + " &7/ &8" + totalPages,
                    List.of("&7共 " + buttons.size() + " 项"), false));
        } else {
            inv.setItem(INFO_SLOT, item(Material.PAPER, "&8ECOS",
                    List.of("&7/ecos web &8网页终端"), false));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof TerminalHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!holder.owner.equals(player.getUniqueId())) return;
        Click click = holder.clicks.get(event.getRawSlot());
        if (click == null) return;

        TerminalHub hub = plugin.getTerminalHub();
        TerminalSession session = hub.session(player);

        if ("ui:close".equals(click.action)) {
            hub.close(player);
            return;
        }
        if ("ui:prev".equals(click.action) || "ui:next".equals(click.action)) {
            if (session == null) return;
            int cur = parseInt(session.get("ui-page"));
            session.put("ui-page", String.valueOf("ui:next".equals(click.action) ? cur + 1 : Math.max(0, cur - 1)));
            playClick(player);
            hub.refresh(player);
            return;
        }
        if (click.action.startsWith("tab:")) {
            hub.click(player, click.action, "");
            return;
        }
        hub.click(player, click.action, click.raw);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof TerminalHolder)
            event.setCancelled(true);
    }

    private void playClick(Player player) {
        try {
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.2f);
        } catch (Throwable ignored) {}
    }

    private static int parseInt(String raw) {
        try { return Integer.parseInt(raw == null ? "0" : raw.trim()); }
        catch (Exception e) { return 0; }
    }

    /** 书页深色不适用黑底提示框，换成同色系亮色。 */
    private static String brighten(String label) {
        if (label == null) return "";
        return label
                .replace("&#2A5F6B", "&#7FD4DE")
                .replace("&#1B4F8A", "&#6FA8FF")
                .replace("&#C45C12", "&#FFB454")
                .replace("&#4A5560", "&#9AA5B1")
                .replace("&#8A8070", "&#66707A")
                .replace("&0", "&f");
    }

    private static Material icon(String id) {
        if (id == null) return Material.PAPER;
        if (id.startsWith("adm-")) return Material.COMMAND_BLOCK;
        if (id.startsWith("tab:")) return Material.PAPER;
        if (id.startsWith("app:")) return Material.BOOK;
        return switch (id) {
            case "checkin" -> Material.CLOCK;
            case "mail" -> Material.PAPER;
            case "pay", "balance" -> Material.GOLD_INGOT;
            case "web-pair" -> Material.MAP;
            case "afk" -> Material.COBWEB;
            case "friends", "friend", "online" -> Material.PLAYER_HEAD;
            case "notices", "notice" -> Material.WRITABLE_BOOK;
            case "leaderboard" -> Material.DIAMOND;
            case "trade" -> Material.EMERALD;
            case "status" -> Material.NAME_TAG;
            case "home", "sethome" -> Material.RED_BED;
            case "tpa", "tpahere" -> Material.ENDER_PEARL;
            case "waypoints" -> Material.FILLED_MAP;
            case "death" -> Material.SKELETON_SKULL;
            case "my-territory" -> Material.GRASS_BLOCK;
            case "hot-places" -> Material.COMPASS;
            case "municipal" -> Material.BELL;
            case "kit" -> Material.CHEST;
            case "lucky" -> Material.AMETHYST_SHARD;
            case "showcase" -> Material.ITEM_FRAME;
            case "music", "music-listen" -> Material.JUKEBOX;
            case "aura" -> Material.BLAZE_POWDER;
            case "events" -> Material.FIREWORK_ROCKET;
            case "skillshop" -> Material.ENCHANTED_BOOK;
            case "link" -> Material.ENDER_CHEST;
            case "list.back" -> Material.ARROW;
            case "info" -> Material.PAPER;
            case "close" -> Material.BARRIER;
            default -> id.startsWith("music.") ? Material.JUKEBOX
                    : id.startsWith("hotel") || id.startsWith("room.") ? Material.RED_BED
                    : id.startsWith("estate") ? Material.OAK_DOOR
                    : id.startsWith("transit") || id.startsWith("tvm.") || id.startsWith("office.")
                            || id.startsWith("ticket.") ? Material.MINECART
                    : Material.PAPER;
        };
    }

    private static ItemStack chrome() {
        return item(Material.LIGHT_GRAY_STAINED_GLASS_PANE, "&r", List.of(), false);
    }

    private static ItemStack item(Material material, String name, List<String> lore, boolean glow) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return stack;
        meta.setDisplayName(ColorUtil.colorize(name));
        if (lore != null && !lore.isEmpty())
            meta.setLore(lore.stream().map(ColorUtil::colorize).toList());
        try {
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS,
                    ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        } catch (Throwable ignored) {}
        if (glow) meta.setEnchantmentGlintOverride(true);
        stack.setItemMeta(meta);
        return stack;
    }

    private static final class TerminalHolder implements InventoryHolder {
        private final UUID owner;
        private final Map<Integer, Click> clicks = new HashMap<>();
        private Inventory inv;
        private String pageId;

        private TerminalHolder(UUID owner) {
            this.owner = owner;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private record Click(String action, String raw) {}
}
