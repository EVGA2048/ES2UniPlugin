package com.etherstories.escore.gui.terminal;

import com.etherstories.escore.ES2UniPlugin;
import com.etherstories.escore.gui.EcosStyle;
import com.etherstories.escore.managers.DeathManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

final class BuiltinPages {
    private BuiltinPages() {}

    // Only the shell destinations are listed. Applications are entered from the launcher.
    static void register(TerminalHub hub, ES2UniPlugin plugin) {
        hub.registerPage(new TerminalPage() {
            public String id() { return "home-screen"; }
            public String label() { return "首页"; }
            public List<String> header(Player p, TerminalSession s) {
                return List.of(p.getName(), "在线 " + Bukkit.getOnlinePlayers().size()
                        + " · " + plugin.getPlaytimeManager().getFormatted(p));
            }
            public List<TerminalButton> buttons(Player p, TerminalSession s) {
                List<TerminalButton> out = new ArrayList<>();
                for (String id : List.of("contacts-app", "navigation-app", "wallet-app", "property-app",
                        "services-app", "music-app", "rewards-app", "equipment-app", "discovery-app", "link-app", "admin")) {
                    if (id.equals("music-app")) {
                        out.add(TerminalButton.of("music", "音乐", "点歌、收藏与播放"));
                        continue;
                    }
                    if (id.equals("transfer-app")) {
                        out.add(TerminalButton.of("app:transfer-app", "服务器跳转", "互通大厅与 VL4 四号谷地"));
                        continue;
                    }
                    if (id.equals("link-app")) {
                        if (Bukkit.getPluginManager().isPluginEnabled("ESLink"))
                            out.add(TerminalButton.of("link", "互通", "跨服市场、箱子与红石"));
                        continue;
                    }
                    TerminalPage app = hub.page(id);
                    if (app != null && app.visible(p))
                        out.add(TerminalButton.of("app:" + id, app.label(), app.hint()));
                }
                return out;
            }
        });
        hub.registerPage(page("inbox", "收件箱", "邮件与服务器公告", true,
                (p, s) -> {
                    List<TerminalButton> out = new ArrayList<>();
                    out.addAll(pick(communicationData(plugin,p), "mail", "notices"));
                    return out;
                }));
        hub.registerPage(new TerminalPage() {
            public String id() { return "account"; }
            public String label() { return "账户"; }
            public List<String> header(Player p, TerminalSession s) { return accountHeader(plugin,p); }
            public List<TerminalButton> buttons(Player p, TerminalSession s) {
                List<TerminalButton> out = new ArrayList<>(pick(accountData(plugin,p), "afk", "web-pair", "newbie"));
                out.addAll(pick(communicationData(plugin,p), "status"));
                out.add(TerminalButton.of("head", "关于 ECOS", "版本信息"));
                return out;
            }
        });
        hub.registerPage(page("contacts-app", "通讯录", "好友、玩家与位置共享", false,
                (p,s) -> pick(communicationData(plugin,p), "friends", "online")));
        hub.registerPage(page("navigation-app", "位置", "家园、坐标、交通", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>(pick(locationData(plugin,p),
                            "home", "sethome", "waypoints", "death", "tpa", "tpahere"));
                    out.add(TerminalButton.of("app:district-list","地区","公开传送点"));
                    if (plugin.getConfigManager().isTransitEnabled())
                        out.add(TerminalButton.of("app:transit-office", "轨道交通", "线路、乘车记录与交通服务"));
                    return out;
                }));
        hub.registerPage(page("wallet-app", "钱包", "余额、转账、交易统计", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>(pick(accountData(plugin,p),"pay","balance"));
                    out.addAll(pick(worldData(plugin,p),"trade"));
                    return out;
                }));
        hub.registerPage(page("property-app", "资产", "领地、房产与住宿", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>(pick(locationData(plugin,p),"my-territory"));
                    out.addAll(pick(worldData(plugin,p),"estate","hotel","hotel-checkout"));
                    return out;
                }));
        hub.registerPage(page("services-app", "公共服务", "委托、保险与回收", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>();
                    out.add(TerminalButton.of("app:jobs", "委托中心", plugin.getJobBoardManager().listActive().size()+" 项开放委托"));
                    out.add(TerminalButton.of("app:insurance", "保险", "整合包更新后的资产恢复"));
                    out.add(TerminalButton.of("app:recycle", "回收站", "查看可回收物品"));
                    out.add(TerminalButton.of("muni.clean", "清理投票", "申请清理掉落物"));
                    return out;
                }));
        hub.registerPage(page("music-app", "音乐", "点歌、收藏与播放", false,
                (p,s) -> pick(mediaData(plugin,p),"music","music-listen")));
        hub.registerPage(page("rewards-app", "日历与奖励", "签到、活动和每日奖励", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>(pick(accountData(plugin,p),"checkin"));
                    out.addAll(pick(worldData(plugin,p),"lucky","kit"));
                    out.addAll(pick(mediaData(plugin,p),"events"));
                    return out;
                }));
        hub.registerPage(page("equipment-app", "装备", "技能与外观", false,
                (p,s) -> pick(mediaData(plugin,p),"skillshop","aura")));
        hub.registerPage(page("discovery-app", "探索", "公开领地、展示与排行榜", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>(pick(locationData(plugin,p),"hot-places"));
                    out.addAll(pick(worldData(plugin,p),"showcase"));
                    out.addAll(pick(communicationData(plugin,p),"leaderboard"));
                    return out;
                }));
        hub.registerPage(page("link-app", "互通", "跨服市场、箱子与红石", false,
                (p,s) -> pick(mediaData(plugin,p),"link")));
        hub.registerPage(page("transfer-app", "服务器跳转", "互通大厅与 VL4 四号谷地", false,
                (p,s) -> {
                    List<TerminalButton> out = new ArrayList<>();
                    String lobby = plugin.getConfigManager().getTransferLobbyAddress();
                    String vl4 = plugin.getConfigManager().getTransferVl4Address();
                    out.add(TerminalButton.of("transfer-lobby", EcosStyle.BOOK_COBALT + "互通大厅",
                            lobby.isBlank() ? "地址未配置（管理员）" : lobby));
                    out.add(TerminalButton.of("transfer-vl4", EcosStyle.BOOK_ORANGE + "VL4 四号谷地",
                            vl4.isBlank() ? "地址未配置（管理员）" : vl4));
                    return out;
                }));
        hub.registerPage(new TerminalPage() {
            public String id() { return "admin"; }
            public String label() { return "管理控制台"; }
            public String hint() { return "服务器管理"; }
            public boolean visible(Player p) { return p.hasPermission("es2uni.admin"); }
            public boolean listed(Player p) { return false; }
            public List<TerminalButton> buttons(Player p, TerminalSession s) { return admin(plugin,p); }
        });
    }

    private interface Buttons {
        List<TerminalButton> get(Player player, TerminalSession session);
    }

    private static TerminalPage page(String id, String label, String hint, boolean listed, Buttons buttons) {
        return new TerminalPage() {
            public String id() { return id; }
            public String label() { return label; }
            public String hint() { return hint; }
            public boolean listed(Player player) { return listed; }
            public List<TerminalButton> buttons(Player player, TerminalSession session) {
                List<TerminalButton> out = new ArrayList<>();
                if (!listed) out.add(TerminalButton.of("list.back", "← 返回"));
                out.addAll(buttons.get(player,session));
                return out;
            }
        };
    }

    private static List<TerminalButton> pick(List<TerminalButton> source, String... ids) {
        List<TerminalButton> out = new ArrayList<>();
        for (String id : ids)
            for (TerminalButton button : source)
                if (id.equals(button.id())) out.add(button);
        return out;
    }

    private static List<String> accountHeader(ES2UniPlugin plugin, Player player) {
        return List.of(player.getName(),
                "在线时长  " + plugin.getPlaytimeManager().getFormatted(player),
                "连接延迟  " + player.getPing() + " ms",
                "状态  " + (plugin.getAfkManager().isAFK(player) ? "离开" : "在线"));
    }

    private static List<TerminalButton> accountData(ES2UniPlugin plugin, Player player) {
        List<TerminalButton> out = new ArrayList<>();
        boolean checked = plugin.getCheckInManager().hasCheckedInToday(player.getUniqueId());
        int streak = plugin.getCheckInManager().getStreak(player.getUniqueId());
        int unread = plugin.getMailManager().unreadCount(player.getUniqueId());
        String stay = plugin.getConfigManager().isHotelEnabled() && plugin.getHotelManager() != null
                ? plugin.getHotelManager().stayLabel(player.getUniqueId()) : null;

        out.add(TerminalButton.of("checkin",
                checked ? EcosStyle.BOOK_JIQING + "签到" : EcosStyle.BOOK_ORANGE + "签到",
                checked ? "已签到 · 连续 " + streak + " · 月历" : "待签到 · 连续 " + streak));
        out.add(TerminalButton.of("mail",
                unread > 0 ? EcosStyle.BOOK_ORANGE + "邮箱" : EcosStyle.BOOK_COBALT + "邮箱",
                unread > 0 ? unread + " 未读" : "暂无未读邮件"));
        if (plugin.getVaultHook().isEnabled()) {
            out.add(TerminalButton.of("pay", EcosStyle.BOOK_ORANGE + "转账",
                    plugin.getVaultHook().format(plugin.getVaultHook().getBalance(player))));
        } else {
            out.add(TerminalButton.of("balance", EcosStyle.BOOK_MUTED + "经济服务未启用", ""));
        }
        out.add(TerminalButton.of("web-pair", EcosStyle.BOOK_JIQING + "网页连接", "查看 ECOS Token"));
        if (stay != null) {
            out.add(TerminalButton.of("hotel-checkout", EcosStyle.BOOK_ORANGE + "退房", stay));
            out.add(TerminalButton.of("hotel", EcosStyle.BOOK_COBALT + "酒店", "打开列表"));
        }
        boolean afk = plugin.getAfkManager().isAFK(player);
        out.add(TerminalButton.of("afk",
                afk ? EcosStyle.BOOK_ORANGE + "AFK" : EcosStyle.BOOK_MUTED + "AFK",
                player.getPing() + "ms"));
        if (plugin.getNewbieGuideManager().shouldShow(player)
                || !plugin.getNewbieGuideManager().isComplete(player.getUniqueId())) {
            out.add(TerminalButton.of("newbie",
                    EcosStyle.BOOK_JIQING + "引导 " + plugin.getNewbieGuideManager().progress(player.getUniqueId()) + "%",
                    "还没做完"));
        }
        return out;
    }

    private static List<TerminalButton> communicationData(ES2UniPlugin plugin, Player player) {
        List<TerminalButton> out = new ArrayList<>();
        int friends = plugin.getFriendManager().getFriends(player.getUniqueId()).size();
        int reqs = plugin.getFriendManager().getPendingRequests(player.getUniqueId()).size();
        int unread = plugin.getMailManager().unreadCount(player.getUniqueId());
        int total = plugin.getMailManager().getMails(player.getUniqueId()).size();
        String status = plugin.getStatusManager().getStatus(player.getUniqueId());
        out.add(TerminalButton.of("friends",
                reqs > 0 ? EcosStyle.BOOK_ORANGE + "好友" : EcosStyle.BOOK_COBALT + "好友",
                friends + " 人" + (reqs > 0 ? "  待处理 " + reqs : "")));
        out.add(TerminalButton.of("mail",
                unread > 0 ? EcosStyle.BOOK_ORANGE + "邮箱" : EcosStyle.BOOK_COBALT + "邮箱",
                "未读 " + unread + " / " + total));
        out.add(TerminalButton.of("online", EcosStyle.BOOK_JIQING + "在线",
                "其他 " + Math.max(0, Bukkit.getOnlinePlayers().size() - 1) + " 人"));
        out.add(TerminalButton.of("notices", EcosStyle.BOOK_INK + "公告",
                plugin.getNoticeManager().getNotices().size() + " 条"));
        out.add(TerminalButton.of("leaderboard", EcosStyle.BOOK_ORANGE + "时长榜", "打开"));
        out.add(TerminalButton.of("status", EcosStyle.BOOK_COBALT + "个人签名",
                status != null ? status : "未设置"));
        return out;
    }

    private static List<TerminalButton> locationData(ES2UniPlugin plugin, Player player) {
        List<TerminalButton> out = new ArrayList<>();
        if (plugin.getEssentialsHook().isEnabled()) {
            out.add(TerminalButton.of("home", EcosStyle.BOOK_COBALT + "家园",
                    plugin.getEssentialsHook().getHomes(player).size() + " 个"));
            out.add(TerminalButton.of("sethome", EcosStyle.BOOK_JIQING + "设家", "在此设家"));
            out.add(TerminalButton.of("tpa", EcosStyle.BOOK_ORANGE + "传送", "TPA 到别人那里"));
            out.add(TerminalButton.of("tpahere", EcosStyle.BOOK_ORANGE + "召唤", "叫别人过来"));
        } else {
            out.add(TerminalButton.of("home", EcosStyle.BOOK_MUTED + "家", "需要 EssentialsX"));
            out.add(TerminalButton.of("tpa", EcosStyle.BOOK_MUTED + "传送", "需要 EssentialsX"));
            out.add(TerminalButton.of("tpahere", EcosStyle.BOOK_MUTED + "召唤", "需要 EssentialsX"));
        }
        out.add(TerminalButton.of("waypoints", EcosStyle.BOOK_COBALT + "坐标",
                plugin.getWaypointManager().get(player.getUniqueId()).size()
                        + " / " + plugin.getWaypointManager().maxPerPlayer()));
        DeathManager.DeathRecord last = plugin.getDeathManager().getLast(player.getUniqueId());
        out.add(TerminalButton.of("death", EcosStyle.BOOK_MUTED + "死亡点",
                last == null ? "还没有"
                        : last.date() + "  " + last.world() + " "
                        + last.x() + "," + last.y() + "," + last.z()));
        out.add(TerminalButton.of("my-territory", EcosStyle.BOOK_JIQING + "领地",
                plugin.getRegionManager().getByOwner(player.getUniqueId()).size() + " 块"));
        out.add(TerminalButton.of("hot-places", EcosStyle.BOOK_ORANGE + "公开领地",
                "公开 " + plugin.getRegionManager().getPublicTerritories().size()));
        return out;
    }

    private static List<TerminalButton> worldData(ES2UniPlugin plugin, Player player) {
        List<TerminalButton> out = new ArrayList<>();
        if (plugin.getConfigManager().isEstateEnabled()) {
            int rooms = plugin.getEstateManager() == null ? 0
                    : plugin.getEstateManager().ownedBy(player.getUniqueId()).size();
            int sale = plugin.getEstateManager() == null ? 0
                    : plugin.getEstateManager().listedForSale().size();
            out.add(TerminalButton.of("estate", EcosStyle.BOOK_JIQING + "房产",
                    "我的 " + rooms + "  待售 " + sale));
        }
        if (plugin.getConfigManager().isHotelEnabled()) {
            String stay = plugin.getHotelManager() == null ? null : plugin.getHotelManager().stayLabel(player.getUniqueId());
            int hotels = plugin.getHotelManager() == null ? 0 : plugin.getHotelManager().all().size();
            if (stay != null) {
                out.add(TerminalButton.of("hotel-checkout", EcosStyle.BOOK_ORANGE + "退房", stay));
                out.add(TerminalButton.of("hotel", EcosStyle.BOOK_COBALT + "酒店", hotels + " 家"));
            } else {
                out.add(TerminalButton.of("hotel", EcosStyle.BOOK_COBALT + "酒店", hotels + " 家"));
            }
        }
        int jobs = plugin.getJobBoardManager().listActive().size();
        out.add(TerminalButton.of("municipal", EcosStyle.BOOK_COBALT + "市政",
                "招工 · 保险" + (plugin.getConfigManager().isTransitEnabled() ? " · 交通" : "")
                        + "  委托 " + jobs));
        out.add(TerminalButton.of("kit", EcosStyle.BOOK_ORANGE + "礼包", "新手包 / 礼包"));
        boolean luckyDone = !plugin.getLuckyBlockManager().canDraw(player.getUniqueId());
        int tickets = plugin.getLuckyBlockManager().getTickets(player.getUniqueId());
        String luckyName = plugin.getLuckyBlockManager().displayName();
        out.add(TerminalButton.of("lucky",
                luckyDone ? EcosStyle.BOOK_MUTED + luckyName : EcosStyle.BOOK_ORANGE + luckyName,
                "额外 " + tickets + (luckyDone && tickets <= 0 ? "  明天再来" : "")));
        var trade = plugin.getTradeStatsManager();
        String vol = plugin.getVaultHook().isEnabled()
                ? plugin.getVaultHook().format(trade.getTotalVolume())
                : String.format("%.2f", trade.getTotalVolume());
        out.add(TerminalButton.of("trade", EcosStyle.BOOK_ORANGE + "交易统计", "今日 " + vol));
        out.add(TerminalButton.of("showcase", EcosStyle.BOOK_JIQING + "展示",
                plugin.getShowcaseManager().all().size() + " 处"));
        return out;
    }

    private static List<TerminalButton> mediaData(ES2UniPlugin plugin, Player player) {
        List<TerminalButton> out = new ArrayList<>();
        plugin.getAllMusicHook().ensureHooked(plugin.getLogger());
        out.add(TerminalButton.of("music", EcosStyle.BOOK_COBALT + "音乐播放器",
                plugin.getAllMusicHook().isAvailable() ? "AllMusic 已连接" : "AllMusic 未加载"));
        if (plugin.getAllMusicHook().isAvailable()) {
            boolean muted = plugin.getAllMusicHook().isMuted(player);
            out.add(TerminalButton.of("music-listen",
                    muted ? EcosStyle.BOOK_ORANGE + "听歌关" : EcosStyle.BOOK_JIQING + "听歌开",
                    muted ? "开启" : "关闭"));
        } else {
            out.add(TerminalButton.of("music-listen", EcosStyle.BOOK_MUTED + "听歌", "AllMusic 未加载"));
        }
        var curAura = plugin.getAuraManager().getEquipped(player.getUniqueId());
        out.add(TerminalButton.of("aura", EcosStyle.BOOK_COBALT + "特效",
                "已拥有 " + plugin.getAuraManager().getOwned(player.getUniqueId()).size()
                        + " / " + com.etherstories.escore.auras.AuraType.values().length
                        + (curAura != null ? "  装备 " + curAura.displayName() : "  未装备")));
        boolean linkOn = Bukkit.getPluginManager().getPlugin("ESLink") != null
                && Bukkit.getPluginManager().getPlugin("ESLink").isEnabled();
        out.add(TerminalButton.of("link",
                linkOn ? EcosStyle.BOOK_JIQING + "互通" : EcosStyle.BOOK_MUTED + "互通",
                linkOn ? "市场 / 箱子 / 红石" : "未装 ESLink"));
        out.add(TerminalButton.of("events", EcosStyle.BOOK_ORANGE + "活动",
                plugin.getEventManager().getAllEvents().size() + " 个"));
        int listed = plugin.getSkillShopManager() == null ? 0
                : plugin.getSkillShopManager().forSale().size();
        out.add(TerminalButton.of("skillshop", EcosStyle.BOOK_COBALT + "技能店", "在售 " + listed));
        return out;
    }

    private static List<TerminalButton> admin(ES2UniPlugin plugin, Player player) {
        List<TerminalButton> out = new ArrayList<>();
        out.add(TerminalButton.of("list.back", "← 返回"));
        out.add(TerminalButton.of("muni.pve", "PVE 工具", "刷怪棒与精英棒"));
        var tax = plugin.getTaxManager();
        out.add(TerminalButton.of("adm-events", EcosStyle.BOOK_ORANGE + "活动", "打开"));
        out.add(TerminalButton.of("adm-bc", EcosStyle.BOOK_ORANGE + "广播", "打开"));
        out.add(TerminalButton.of("adm-reload", EcosStyle.BOOK_MUTED + "重载", "执行"));
        out.add(TerminalButton.of("adm-territory", EcosStyle.BOOK_COBALT + "领地",
                plugin.getRegionManager().getAllTerritories().size() + " 块"));
        out.add(TerminalButton.of("adm-regions", EcosStyle.BOOK_COBALT + "地区",
                plugin.getRegionManager().getDistricts().size() + " 个"));
        out.add(TerminalButton.of("adm-kit", EcosStyle.BOOK_ORANGE + "礼包", "打开"));
        out.add(TerminalButton.of("adm-tax", EcosStyle.BOOK_INK + "税收",
                "转账 " + (tax.isPayTaxEnabled() ? "开" : "关")
                        + "  箱子店 " + (tax.isQuickShopTaxEnabled() ? "开" : "关")));
        if (plugin.getConfigManager().isEstateEnabled()) {
            out.add(TerminalButton.of("adm-estate", EcosStyle.BOOK_JIQING + "房产",
                    plugin.getEstateManager().all().size() + " 间"));
        }
        out.add(TerminalButton.of("adm-grant", EcosStyle.BOOK_ORANGE + "发放", "补签券 / 幸运方块"));
        String lobby = plugin.getConfigManager().getTransferLobbyAddress();
        String vl4 = plugin.getConfigManager().getTransferVl4Address();
        out.add(TerminalButton.of("adm-transfer-lobby", EcosStyle.BOOK_COBALT + "大厅地址",
                lobby.isBlank() ? "未配置" : lobby));
        out.add(TerminalButton.of("adm-transfer-vl4", EcosStyle.BOOK_ORANGE + "VL4 地址",
                vl4.isBlank() ? "未配置" : vl4));
        out.add(TerminalButton.of("adm-skillshop", EcosStyle.BOOK_COBALT + "技能上架",
                "在售 " + plugin.getSkillShopManager().forSale().size()));
        return out;
    }
}
