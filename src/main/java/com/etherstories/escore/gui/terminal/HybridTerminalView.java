package com.etherstories.escore.gui.terminal;

import org.bukkit.entity.Player;

/**
 * 终端视图分发：
 * - 客户端装了 ECOS UI 且服务端 ui-mode=auto → 下发客户端界面
 * - 否则 → 插件箱子界面（或书页）
 */
public final class HybridTerminalView implements TerminalView {
    private final TerminalView fallback;
    private final ClientUiBridge bridge;

    public HybridTerminalView(TerminalView fallback, ClientUiBridge bridge) {
        this.fallback = fallback;
        this.bridge = bridge;
    }

    @Override
    public void open(Player player, TerminalSession session) {
        if (bridge != null && bridge.useClientUi(player)) {
            bridge.openScreen(player, session);
        } else {
            fallback.open(player, session);
        }
    }

    @Override
    public void refresh(Player player, TerminalSession session) {
        if (bridge != null && bridge.useClientUi(player)) {
            bridge.refreshScreen(player, session);
        } else {
            fallback.refresh(player, session);
        }
    }

    @Override
    public void close(Player player) {
        if (bridge != null && bridge.useClientUi(player)) {
            bridge.closeScreen(player);
        } else {
            fallback.close(player);
        }
    }
}
