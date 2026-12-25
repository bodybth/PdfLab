# =============================================================================
# PdfLab v1.0.0 ProGuard / R8 Rules
# =============================================================================

# Preserve readable crash stack traces, annotations, and generic signatures
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions
-renamesourcefileattribute SourceFile

# Preserve Kotlin metadata & enum values()/valueOf() used reflectively
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# -----------------------------------------------------------------------------
# App Workers, Data Models & Coroutines
# -----------------------------------------------------------------------------
-keep class com.pdflab.app.core.LongJobWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.pdflab.app.core.RecentOutput { *; }
-keep class com.pdflab.app.engine.pdf.PdfEditSessionState { *; }
-keep class com.pdflab.app.engine.pdf.EditPageItem { *; }
-keep class com.pdflab.app.engine.pdf.EditWatermarkConfig { *; }
-keep class com.pdflab.app.engine.pdf.EditPageNumberConfig { *; }
-keep class com.pdflab.app.engine.pdf.EditMetadataConfig { *; }
-keep class com.pdflab.app.engine.pdf.EditExportOptions { *; }
-keep class com.pdflab.app.engine.pdf.PageAnnotation { *; }
-keep class * implements com.pdflab.app.engine.pdf.PageAnnotation { *; }

# -----------------------------------------------------------------------------
# PDFBox-Android (fonts, cmaps, glyphs, filters, security handlers)
# -----------------------------------------------------------------------------
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }
-keep class com.tom_roush.harmony.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn com.tom_roush.harmony.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**

# -----------------------------------------------------------------------------
# BouncyCastle (AES-256 PDF encryption / decryption via JCE reflection)
# -----------------------------------------------------------------------------
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.cert.** { *; }
-keep class org.bouncycastle.cms.** { *; }
-keep class org.bouncycastle.operator.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

# -----------------------------------------------------------------------------
# Tesseract4Android / Leptonica (JNI native methods & C++ callbacks)
# -----------------------------------------------------------------------------
-keep class com.googlecode.tesseract.** { *; }
-keep class com.googlecode.leptonica.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-dontwarn com.googlecode.tesseract.**
-dontwarn com.googlecode.leptonica.**

# -----------------------------------------------------------------------------
# Google ML Kit (Document Scanner, Subject Segmentation) & Play Services ModuleInstall
# -----------------------------------------------------------------------------
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.common.moduleinstall.** { *; }
-keep class com.google.android.gms.common.api.** { *; }
-keep class com.google.android.gms.dynamite.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn com.google.android.datatransport.**

# -----------------------------------------------------------------------------
# CameraX, WorkManager, DataStore, ExifInterface, ZXing, CommonMark, CSV
# -----------------------------------------------------------------------------
-keep class androidx.camera.** { *; }
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }
-keep class androidx.work.** { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class androidx.exifinterface.media.ExifInterface { *; }
-keep class androidx.datastore.** { *; }
-keep class com.google.zxing.** { *; }
-keep class org.commonmark.** { *; }
-keep class org.apache.commons.csv.** { *; }
-dontwarn androidx.camera.**
-dontwarn com.google.zxing.**
-dontwarn org.commonmark.**
-dontwarn org.apache.commons.csv.**
