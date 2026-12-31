package dz.bil.evolva

object Core {
    init { System.loadLibrary("evolva") }
    external fun handle(input: String): String
}
