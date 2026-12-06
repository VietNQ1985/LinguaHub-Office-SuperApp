package com.linguahub.interpreter.offline

object HyMtNative {

    interface TokenCallback {
        fun onToken(piece: String)
    }

    private val libraryLoaded: Boolean = try {
        System.loadLibrary("hymt_jni")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    fun isLibraryLoaded(): Boolean = libraryLoaded

    fun init(nativeLibDir: String?): Boolean {
        if (!libraryLoaded) return false
        return nativeInit(nativeLibDir)
    }

    fun loadModel(modelPath: String, threads: Int): Boolean {
        if (!libraryLoaded) return false
        return nativeLoadModel(modelPath, threads)
    }

    fun translate(prompt: String, maxTokens: Int = 256, onToken: (String) -> Unit): String {
        if (!libraryLoaded) {
            throw IllegalStateException("Thư viện native ARM NEON (libhymt_jni.so) chưa được đóng gói trong bản APK này.")
        }
        val callback = object : TokenCallback {
            override fun onToken(piece: String) {
                onToken(piece)
            }
        }
        val raw = nativeTranslate(prompt, maxTokens, callback)
            ?: throw IllegalStateException("Không thể chạy dịch ngoại tuyến HY-MT1.5.")
        return HyMtPromptBuilder.stripSpecialTokens(raw)
    }

    fun cancel() {
        if (libraryLoaded) nativeCancel()
    }

    fun unload() {
        if (libraryLoaded) nativeUnload()
    }

    fun systemInfo(): String {
        if (!libraryLoaded) return "Native library not loaded"
        return nativeSystemInfo().orEmpty()
    }

    private external fun nativeInit(nativeLibDir: String?): Boolean
    private external fun nativeLoadModel(modelPath: String, threads: Int): Boolean
    private external fun nativeTranslate(prompt: String, maxTokens: Int, callback: TokenCallback): String?
    private external fun nativeCancel()
    private external fun nativeUnload()
    private external fun nativeSystemInfo(): String?
}
