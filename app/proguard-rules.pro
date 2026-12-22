# PDFBox resolves security providers and handlers by name.
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { public <init>(); }
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler { public <init>(...); }
# Optional PDFBox JPEG 2000 extension, absent in the original build as well.
-dontwarn com.gemalto.jp2.JP2Decoder
