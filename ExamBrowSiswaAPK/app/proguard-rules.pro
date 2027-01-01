# Pertahankan atribut anotasi agar @JavascriptInterface terbaca WebView
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Wajib pertahankan seluruh metode jembatan JavaScript untuk Vault Offline & Queue Submit
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepclassmembers class com.exambrow.siswa.MainActivity$ExamVaultJsBridge {
    <methods>;
}

# Pertahankan kelas yang didaftarkan di AndroidManifest.xml
-keep public class com.exambrow.siswa.MainActivity
-keep public class com.exambrow.siswa.ManageSpaceActivity
-keep public class com.exambrow.siswa.ExamDeviceAdminReceiver
-keep public class com.exambrow.siswa.ExamAutoSyncJobService

# Optimasi aman tanpa menghapus logika kriptografi & deteksi lingkungan
-dontwarn org.json.**
-repackageclasses 'eb'
-allowaccessmodification
