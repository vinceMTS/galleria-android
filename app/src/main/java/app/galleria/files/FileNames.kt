package app.galleria.files

/** Pure rules for file and folder names, kept apart so they can be tested. */
object FileNames {
    /**
     * A name not taken yet in the destination: `IMG_1.jpg` → `IMG_1 (1).jpg` → `IMG_1 (2).jpg`.
     * Nothing is ever overwritten.
     */
    fun unique(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        var n = 1
        while (true) {
            val candidate = "$base ($n)$ext"
            if (!exists(candidate)) return candidate
            n++
        }
    }

    /** A folder name typed by the user, cleaned up; null if it cannot be used. */
    fun folderName(input: String): String? {
        val name = input.trim()
        if (name.isEmpty() || name == "." || name == "..") return null
        if (name.startsWith('.')) return null // hidden folders are invisible to MediaStore
        if (name.any { it in FORBIDDEN || it.code < 32 }) return null
        if (name.length > 100) return null
        return name
    }

    private const val FORBIDDEN = "/\\:*?\"<>|"

    /** The temporary name used while copying: hidden, so MediaStore never lists a half copy. */
    fun temporary(name: String): String = ".$name.galleria-tmp"

    fun isTemporary(name: String): Boolean = name.startsWith('.') && name.endsWith(".galleria-tmp")
}
