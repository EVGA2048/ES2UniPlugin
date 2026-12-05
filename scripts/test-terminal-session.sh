#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
cat > "$tmp/TerminalSessionSmoke.java" <<'JAVA'
import com.etherstories.escore.gui.terminal.TerminalSession;
import java.util.List;
public class TerminalSessionSmoke {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        var s = new TerminalSession();
        s.reset("home-screen");
        s.navigate("wallet-app");
        s.put("off","14");
        s.navigate("player-select");
        s.navigate("pay-confirm");
        check(s.trail().equals(List.of("home-screen","wallet-app","player-select","pay-confirm")));
        check(s.pop() && s.pageId().equals("player-select"));
        s.navigate("wallet-app");
        check(s.pageId().equals("wallet-app") && "14".equals(s.get("off")));
        check(s.trail().equals(List.of("home-screen","wallet-app")));
        s.reset("inbox");
        check(!s.hasBack() && s.get("off")==null && s.trail().equals(List.of("inbox")));
        for (int i=0;i<50;i++) s.navigate("page-"+i);
        check(s.trail().size()==33);
        System.out.println("ECOS navigation history checks passed");
    }
}
JAVA
javac -d "$tmp" src/main/java/com/etherstories/escore/gui/terminal/TerminalSession.java "$tmp/TerminalSessionSmoke.java"
java -cp "$tmp" TerminalSessionSmoke
