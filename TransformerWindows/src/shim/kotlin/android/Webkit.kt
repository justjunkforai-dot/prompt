@file:Suppress("unused")
package android.webkit

class MimeTypeMap private constructor() {
    fun getMimeTypeFromExtension(ending: String): String? = types[ending.lowercase()] ?: java.net.URLConnection.guessContentTypeFromName("a.$ending")
    fun getExtensionFromMimeType(type: String?): String? = types.entries.firstOrNull { it.value == type }?.key
    companion object {
        private val one = MimeTypeMap()
        @JvmStatic fun getSingleton() = one
        private val types = ("jpg image/jpeg,jpeg image/jpeg,png image/png,gif image/gif,webp image/webp,heic image/heic,heif image/heif,avif image/avif,bmp image/bmp,tif image/tiff,tiff image/tiff,svg image/svg+xml,ico image/x-icon,psd image/vnd.adobe.photoshop," +
            "mp4 video/mp4,m4v video/x-m4v,mov video/quicktime,mkv video/x-matroska,webm video/webm,avi video/x-msvideo,3gp video/3gpp,ts video/mp2t,mpg video/mpeg,wmv video/x-ms-wmv,flv video/x-flv," +
            "mp3 audio/mpeg,m4a audio/mp4,aac audio/aac,ogg audio/ogg,opus audio/opus,oga audio/ogg,flac audio/flac,wav audio/x-wav,wma audio/x-ms-wma,aif audio/x-aiff,mid audio/midi," +
            "pdf application/pdf,zip application/zip,7z application/x-7z-compressed,rar application/vnd.rar,tar application/x-tar,gz application/gzip,txt text/plain,html text/html,htm text/html,css text/css,csv text/csv,xml text/xml,json application/json,js text/javascript,md text/markdown,rtf application/rtf,srt application/x-subrip,vtt text/vtt," +
            "docx application/vnd.openxmlformats-officedocument.wordprocessingml.document,xlsx application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,pptx application/vnd.openxmlformats-officedocument.presentationml.presentation,doc application/msword,xls application/vnd.ms-excel,ppt application/vnd.ms-powerpoint," +
            "odt application/vnd.oasis.opendocument.text,ods application/vnd.oasis.opendocument.spreadsheet,odp application/vnd.oasis.opendocument.presentation,epub application/epub+zip,ttf font/ttf,otf font/otf,woff font/woff,woff2 font/woff2,m3u audio/x-mpegurl,m3u8 audio/x-mpegurl,apk application/vnd.android.package-archive").split(',').associate { it.substringBefore(' ') to it.substringAfter(' ') }
    }
}
