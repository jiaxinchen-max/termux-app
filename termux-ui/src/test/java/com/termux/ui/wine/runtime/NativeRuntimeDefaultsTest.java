package com.termux.ui.wine.runtime;

import com.termux.ui.wine.domain.*;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class NativeRuntimeDefaultsTest {
    @Test public void wineUsesNumericReleaseVersionsRatherThanIndexOrderOrArchiveRevisions(){
        assertEquals("glibc_wine_10.0",NativeWineVersions.latest(Arrays.asList("glibc_wine_9.3-vanilla","glibc_wine_9.0-staging","glibc_wine_10.0","glibc_proton_11.0")));
        assertEquals("glibc_wine_10.10",NativeWineVersions.latest(Arrays.asList("glibc_wine_10.9","glibc_wine_10.10","custom-wine-99")));
        assertEquals("glibc_wine_11.0",NativeWineVersions.latest(Arrays.asList("glibc_wine_11.0","glibc_wine_10.9",null)));
        assertEquals("glibc_wine_10.0",NativeWineVersions.latest(Collections.singletonList("glibc_wine_9.3-vanilla")));
    }
    @Test public void defaultsStayAtTheHighestPublishedVersionOfEachFamily()throws Exception{
        String json;
        try(InputStream input=getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")){
            assertNotNull(input);json=new String(input.readAllBytes(),StandardCharsets.UTF_8);
        }
        JSONArray rows=new JSONObject(json).getJSONArray("packages");Set<String> ids=new HashSet<>();List<String> wines=new ArrayList<>();
        Map<String,String> defaults=new LinkedHashMap<>();
        defaults.put("glibc_wine_([0-9.]+)(?:-.*)?",NativeWineVersions.DEFAULT_ID);
        defaults.put("glibc_box64_([0-9.]+)",NativeBox64Versions.DEFAULT_ID);
        defaults.put("native-turnip-v([0-9.]+)",RuntimeProfilePresets.NATIVE_DEFAULT_GRAPHICS);
        defaults.put("native-dxvk-(?:(?:gplasync|async)-)?([0-9.]+)",RuntimeProfilePresets.NATIVE_DEFAULT_DX);
        for(int i=0;i<rows.length();i++){
            String id=rows.getJSONObject(i).getString("id");ids.add(id);wines.add(id);
            for(Map.Entry<String,String> entry:defaults.entrySet()){
                Matcher candidate=Pattern.compile(entry.getKey()).matcher(id),current=Pattern.compile(entry.getKey()).matcher(entry.getValue());
                assertTrue(current.matches());
                if(candidate.matches())assertTrue(id+" exceeds default "+entry.getValue(),NativeWineVersions.compareReleaseNumbers(candidate.group(1),current.group(1))<=0);
            }
        }
        for(String selected:defaults.values())assertTrue(selected,ids.contains(selected));
        assertEquals(NativeWineVersions.DEFAULT_ID,NativeWineVersions.latest(wines));
    }
    @Test public void allPresetWineDefaultsAreLatestAndExplicitOlderBox64RemainsSupported(){
        for(RuntimeProfilePreset preset:RuntimeProfilePreset.values())if(preset!=RuntimeProfilePreset.CUSTOM)
            assertEquals(NativeWineVersions.DEFAULT_ID,RuntimeProfilePresets.create("game",preset).getWinePackage());
        assertEquals("glibc_box64_0.4.4",NativeBox64Versions.selectedId(null));
        assertEquals("glibc_box64_0.2.8",NativeBox64Versions.selectedId("glibc_box64_0.2.8"));
        assertTrue(NativeBox64Versions.isBuiltIn("glibc_box64_0.2.8"));
    }
}
