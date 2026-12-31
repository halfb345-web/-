package dz.bil.closer;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Runs inside Shizuku's process, with adb shell rights. */
public class ShellService extends IShell.Stub {
    @Override public void destroy() { System.exit(0); }

    @Override public String run(String cmd) {
        try {
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String l; (l = r.readLine()) != null; ) out.append(l).append('\n');
            }
            return p.waitFor() == 0 ? out.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }
}
