package com.etherstories.escore.gui;

import com.etherstories.escore.ES2UniPlugin;
import com.etherstories.escore.managers.InsuranceManager;
import com.etherstories.escore.utils.ColorUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class InsuranceGUI {

    public static final String TITLE = ColorUtil.colorize("&b&l保险柜");

    public static final int SLOT_BACKUP = 11;
    public static final int SLOT_CLAIM = 15;
    public static final int SLOT_INFO = 13;
    public static final int SLOT_BACK = 48;
    public static final int SLOT_CLOSE = 49;

    private final ES2UniPlugin plugin;
    private final Map<UUID, List<String>> claimSlots = new HashMap<>();

    public InsuranceGUI(ES2UniPlugin plugin) { this.plugin = plugin; }

    public void open(Player player) {
        Inventory inv = EcosHolder.of("insurance", 54, TITLE);
        for (int i = 0; i < 54; i++)
            inv.setItem(i, ECOSTerminalGUI.bg(Material.LIGHT_BLUE_STAINED_GLASS_PANE));

        List<InsuranceManager.Backup> hist = plugin.getInsuranceManager().getHistory(player.getUniqueId());
        InsuranceManager.Backup bak = plugin.getInsuranceManager().getBackup(player.getUniqueId());
        inv.setItem(SLOT_INFO, ECOSTerminalGUI.item(Material.BOOK,
                "&b资产恢复",
                List.of(" &7整合包更新后的背包数据恢复",
                        " &7保留最近 &f" + plugin.getInsuranceManager().historySize() + " &7次备份",
                        " &7恢复物品及赔付 &e" + (int) plugin.getInsuranceManager().compensation(),
                        bak == null ? " &8当前无备份"
                                : " &7最新: &f" + bak.timeLabel() + " &8(" + bak.itemCount() + "件)",
                        " &7历史份数: &f" + hist.size())));

        inv.setItem(SLOT_BACKUP, ECOSTerminalGUI.item(Material.CHEST,
                "&a立即备份背包",
                List.of("&7写入历史快照",
                        "&8空包 / 物品骤减不会写入")));

        inv.setItem(SLOT_CLAIM, ECOSTerminalGUI.item(Material.TOTEM_OF_UNDYING,
                "&e申请恢复",
                List.of("&7"+plugin.getInsuranceManager().claimStatus(player.getUniqueId()))));

        List<String> ids = new ArrayList<>();
        if (player.hasPermission("es2uni.admin")) {
            List<InsuranceManager.Claim> pending = plugin.getInsuranceManager().pendingClaims();
            int slot = 27;
            for (InsuranceManager.Claim c : pending) {
                if (slot >= 45) break;
                ids.add(c.id);
                int n = plugin.getInsuranceManager().getHistory(c.player).size();
                String place = c.coverPlace == null || c.coverPlace.isBlank() ? "未记录" : c.coverPlace;
                inv.setItem(slot, ECOSTerminalGUI.item(Material.PAPER,
                        (c.covered ? "&a" : "&e") + "理赔 #" + c.id + " &f" + c.playerName,
                        List.of(" &7范围: " + (c.covered ? "&a" + place : "&8不在保障 · " + place),
                                " &7可选备份: &f" + n + " 份",
                                " &7赔偿: &e" + (int) plugin.getInsuranceManager().compensation(),
                                "",
                                "&a左键: 打开备份选择",
                                "&c右键: 拒绝")));
                slot++;
            }
            if (pending.isEmpty()) {
                inv.setItem(31, ECOSTerminalGUI.item(Material.LIME_DYE, "&7暂无历史待处理申请", null));
            }
        }
        claimSlots.put(player.getUniqueId(), ids);

        inv.setItem(SLOT_BACK, ECOSTerminalGUI.item(Material.ARROW, "&7返回管理处", null));
        inv.setItem(SLOT_CLOSE, ECOSTerminalGUI.item(Material.BARRIER, "&c关闭", null));
        EcosHolder.open(player, inv);
    }

    public String getClaimId(Player player, int slot) {
        List<String> ids = claimSlots.get(player.getUniqueId());
        if (ids == null) return null;
        int idx = slot - 27;
        if (idx < 0 || idx >= ids.size()) return null;
        return ids.get(idx);
    }

    public void cleanup(Player player) { claimSlots.remove(player.getUniqueId()); }
}
