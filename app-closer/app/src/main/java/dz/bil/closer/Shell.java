package dz.bil.closer;

final class Shell {
    /** Lists the activities on screen, so the app being used is never closed. */
    static final String RESUMED = "dumpsys activity activities | grep ResumedActivity || true";

    static boolean onScreen(String resumed, String pkg) {
        return resumed != null && resumed.contains(" " + pkg + "/");
    }

    /** ADB's shell: service gives no exit code, so ask the shell to print it. */
    static String wrap(String cmd) { return "(" + cmd + ") 2>&1; echo \":$?\""; }

    static String result(String raw) {
        String s = raw.trim();
        return s.equals(":0") || s.endsWith("\n:0") ? s.substring(0, s.length() - 2) : null;
    }
}
