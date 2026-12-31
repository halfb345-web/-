package dz.bil.closer;

interface IShell {
    void destroy() = 16777114; // reserved by Shizuku
    String run(String cmd) = 1; // output, or null if the command failed
}
