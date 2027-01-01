package app.noskel

/** The functions in noskel.cpp. Everything here blocks: call it from [Engine]. */
object Native {
    fun interface Progress { fun on(fraction: Float) }
    fun interface Listener { fun on(text: ByteArray, thinking: ByteArray, tokens: Int) }

    init { System.loadLibrary("noskel") }

    external fun init(libraryDir: String)
    external fun load(path: String, mmproj: String?, context: Int, threads: Int, cores: Long, progress: Progress): String?
    external fun unload()
    external fun stop()
    external fun sees(): Boolean
    external fun thinks(): Boolean
    external fun bench(): FloatArray
    external fun bandwidth(cores: Long): Float
    external fun generate(
        roles: Array<String>, texts: Array<ByteArray>, pictures: Array<String?>,
        think: Boolean, temperature: Float, maxTokens: Int, listener: Listener,
    ): FloatArray?
    external fun error(): String
}
