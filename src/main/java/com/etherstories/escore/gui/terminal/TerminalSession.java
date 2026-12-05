package com.etherstories.escore.gui.terminal;

import java.util.HashMap;
import java.util.Map;
import java.util.ArrayDeque;
import java.util.List;

/** 一名玩家的终端会话。扩展字段给以后分页、筛选、选中项用。 */
public final class TerminalSession {
    private String pageId;
    private record Frame(String page, String offset, String inventoryPage) {}
    private final ArrayDeque<Frame> history = new ArrayDeque<>();

    public void navigate(String next) {
        if (next == null || next.equals(pageId)) return;
        if (trail().contains(next)) {
            while (pop() && !next.equals(pageId)) { }
            return;
        }
        if (pageId != null) {
            if (history.size() >= 32) history.removeFirst();
            history.addLast(new Frame(pageId, get("off"), get("ui-page")));
        }
        pageId = next;
        put("off", "0");
        put("ui-page", "0");
    }
    public void reset(String next) {
        history.clear();
        extra.clear();
        pageId = next;
    }
    public boolean hasBack() { return !history.isEmpty(); }
    public List<String> trail() {
        var result = new java.util.ArrayList<String>();
        for (Frame frame : history) result.add(frame.page());
        if (pageId != null) result.add(pageId);
        return List.copyOf(result);
    }
    public boolean pop() {
        Frame frame = history.pollLast();
        if (frame == null) return false;
        pageId = frame.page();
        put("off", frame.offset());
        put("ui-page", frame.inventoryPage());
        put("ui-for", pageId);
        return true;
    }
    private final long openedAt = System.currentTimeMillis();
    private final Map<String, String> extra = new HashMap<>();

    public String pageId() { return pageId; }
    public void setPageId(String pageId) { this.pageId = pageId; }
    public long openedAt() { return openedAt; }

    public String get(String key) { return extra.get(key); }
    public void put(String key, String value) {
        if (value == null) extra.remove(key);
        else extra.put(key, value);
    }
    public Map<String, String> extra() { return extra; }
}
