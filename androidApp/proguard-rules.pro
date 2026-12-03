-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}

-keep,includedescriptorclasses class com.slereader.core.storage.** { *; }
-keep,includedescriptorclasses class com.slereader.ui.platform.** { *; }
