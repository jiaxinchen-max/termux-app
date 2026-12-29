package com.termux.ui.components.index;

import com.termux.ui.activity.RuntimeComponentVersions;
import com.termux.ui.components.install.WineComponentCleanup;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.*;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class ComponentMenuCatalogTest {
    @Test public void packagedMenuCoversEveryPinnedComponentAndOnlineCandidate() throws Exception {
        ComponentIndex index;
        try (InputStream input=getClass().getResourceAsStream("/termux-app-packages/index-v1.json")) {
            index=new ComponentIndexParser().parse(input);
        }
        ComponentMenuCatalog menu=ComponentMenuCatalog.get();
        Set<String> ids=new HashSet<>(), leaves=new HashSet<>();
        for(ComponentDescriptor d:index.getComponents()) {
            ids.add(d.getId()); leaves.add(menu.group(d.getId()));
            assertNotNull(d.getId(), menu.groupInfo(menu.group(d.getId())));
            assertTrue(menu.path(d).startsWith(menu.group(d.getId())+"/"));
            if(WineComponentCleanup.isWine(d.getId())) {
                Set<String> owned=new HashSet<>(WineComponentCleanup.componentIds(d.getId()));
                owned.remove(d.getId()); assertEquals(owned,new HashSet<>(menu.owned(d.getId())));
            }
            for(GameRuntimeBackendType backend:GameRuntimeBackendType.values())
                for(CustomRuntimeComponent.Kind kind:CustomRuntimeComponent.Kind.values())
                    if(RuntimeComponentVersions.accepts(d,kind,backend,null)) {
                        assertFalse(menu.group(d.getId()).startsWith("environment/"));
                        if(kind==CustomRuntimeComponent.Kind.DXVK)
                            assertEquals(menu.group(d.getId()).endsWith("dxvk-gpl-async"),DxvkFamily.of(d.getId(),d.getDisplayName())==DxvkFamily.GPL_ASYNC);
                    }
        }
        assertEquals(82,ids.size()); assertEquals(ids,menu.ids()); assertEquals(19,leaves.size());
        assertEquals(5,menu.children("",index.getComponents()).size());
        assertEquals(2,menu.children("graphics/turnip-zink",index.getComponents()).size());
        assertEquals(2,menu.children("graphics/vortek",index.getComponents()).size());
        assertEquals("graphics/vortek/zink", menu.group(ZinkComponents.VORTEK_ID));
    }
}
