package com.termux.ide.designer.widgets;

/** Public JVM entry of the unchanged remotely built Kotlin resource reference parser. */
public final class SdkReferences {
    public static int resourceId(byte packageId,byte typeId,short entryId){return com.android.aaptcompiler.ResourceFileKt.resourceIdFromParts(packageId,typeId,entryId);}
    public static com.android.aaptcompiler.ReferenceInfo tryParseReference(String value){
        return com.android.aaptcompiler.ResourceUtilsKt.tryParseReference(value);
    }
    public static com.android.aaptcompiler.ConfigDescription parseConfiguration(String value){return com.android.aaptcompiler.ConfigDescriptionKt.parse(value);}
    public static com.android.aaptcompiler.BinaryPrimitive tryParseInt(String value){return com.android.aaptcompiler.ResourceUtilsKt.tryParseInt(value);}
    public static com.android.aaptcompiler.BinaryPrimitive tryParseBool(String value){return com.android.aaptcompiler.ResourceUtilsKt.tryParseBool(value);}
    public static com.android.aaptcompiler.BinaryPrimitive tryParseFlagSymbol(com.android.aaptcompiler.AttributeResource attr,String value){return com.android.aaptcompiler.ResourceUtilsKt.tryParseFlagSymbol(attr,value);}
    public static com.android.aaptcompiler.android.ResValue stringToFloat(String value){return com.android.aaptcompiler.android.ResourceTypesKt.stringToFloat(value);}
    private SdkReferences(){}
}
