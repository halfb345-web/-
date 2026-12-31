package dz.bil.closer;

final class Shell {
    /** Lists the activities on screen, so the app being used is never closed. */
    static final String RESUMED = "dumpsys activity activities | grep ResumedActivity || true";

    static boolean onScreen(String resumed, String pkg) {
        return resumed != null && resumed.contains(" " + pkg + "/");
    }
}
