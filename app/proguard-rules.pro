# Readable crash reports: line numbers stay, file names are replaced
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Names that are stored in notes, backups or settings and read back with valueOf()
-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}

# OkHttp mentions TLS libraries that Android phones don't have
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
