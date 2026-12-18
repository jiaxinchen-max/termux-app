package com.termux.ui.wine.runtime;
import com.termux.ui.wine.domain.*;
import com.termux.ui.wine.data.ProotBindingStore;
import com.termux.ui.components.index.*;
import com.termux.ui.components.install.*;
import com.termux.ui.activity.RuntimeComponentVersions;
import com.termux.ui.domain.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class OpenGLComponentsTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 @Test public void versionPageKeepsMissingSelectionsOnlyForItsOwnGraphicsFamily() {
  assertEquals("",RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VIRGL_CLIENT,"turnip"));
  assertEquals("",RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.WINED3D,"shared-dxvk-2.7.1"));
  assertEquals("mesa-virgl-24.0.0-devel",RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VIRGL_CLIENT,"mesa-virgl-24.0.0-devel"));
  assertEquals("rootfs-virgl-mesa",RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VIRGL_CLIENT,"rootfs-virgl-mesa"));
  assertEquals("shared-wined3d-10.0",RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.WINED3D,"shared-wined3d-10.0"));
  assertEquals("wined3d",RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.WINED3D,"wined3d"));
 }
 @Test public void catalogCandidatesHaveExactRolesAndHangoverCannotSelectAmd64Dlls() throws Exception {
  ComponentIndex index;
  try(InputStream in=getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")){index=new ComponentIndexParser().parse(in);}
  for(GameRuntimeBackendType b:GameRuntimeBackendType.values()) {
   for(String id:OpenGLComponents.WINED3D) {
    ComponentDescriptor d=index.find(id).get();
    assertTrue(RuntimeComponentVersions.accepts(d,CustomRuntimeComponent.Kind.WINED3D,b,RuntimeTranslator.BOX64));
    assertFalse(RuntimeComponentVersions.accepts(d,CustomRuntimeComponent.Kind.WINED3D,b,RuntimeTranslator.HANGOVER));
    assertFalse(RuntimeComponentVersions.accepts(d,CustomRuntimeComponent.Kind.VIRGL_HOST,b,null));
   }
   for(String id:OpenGLComponents.HOSTS)assertTrue(RuntimeComponentVersions.accepts(index.find(id).get(),CustomRuntimeComponent.Kind.VIRGL_HOST,b,null));
   for(String id:OpenGLComponents.CLIENTS)assertTrue(RuntimeComponentVersions.accepts(index.find(id).get(),CustomRuntimeComponent.Kind.VIRGL_CLIENT,b,null));
  }
 }
 @Test public void exactClientAndDefaultOrExplicitHostReachDependencyResolver() throws Exception {
  for(GameRuntimeBackendType b:GameRuntimeBackendType.values()) {
   RuntimeProfile p=profile(b,"shared-wined3d-10.0",Collections.emptyMap());
   Set<String> ids=b==GameRuntimeBackendType.ROOTFS_PROOT?new ProotDependencyResolver().requiredComponentIds(p,null):new GlibcTermuxBoxBackend().requiredComponentIds(p);
   assertTrue(ids.contains(p.getGraphicsDriver()));assertTrue(ids.contains(OpenGLComponents.DEFAULT_HOST));assertTrue(ids.contains(p.getDxWrapper()));
   RuntimeProfile custom=profile(b,"shared-wined3d-10.0",Collections.singletonMap(OpenGLComponents.HOST_KEY,OpenGLComponents.HOSTS.get(2)));
   assertEquals(OpenGLComponents.HOSTS.get(2),OpenGLComponents.host(custom));
   try {OpenGLComponents.validateCombination(profile(b,"shared-dxvk-2.7.1",Collections.emptyMap()));fail();}catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("virgl_vulkan"));}
  }
 }
 @Test public void exactGraphicsSelectionsSurviveProfileSaveAndReloadOnBothBackends() throws Exception {
  for(GameRuntimeBackendType backend:GameRuntimeBackendType.values()) {
   RuntimeProfile selected=profile(backend,"shared-wined3d-10.0",
       Collections.singletonMap(OpenGLComponents.HOST_KEY,"virglrenderer-host-1.1.1-5"));
   com.termux.ui.wine.data.FileRuntimeProfileRepository repository=
       new com.termux.ui.wine.data.FileRuntimeProfileRepository(temp.newFolder());
   repository.save(selected);
   RuntimeProfile reloaded=repository.find(selected.getId()).get();
   assertEquals(selected.getGraphicsDriver(),reloaded.getGraphicsDriver());
   assertEquals(selected.getDxWrapper(),reloaded.getDxWrapper());
   assertEquals("virglrenderer-host-1.1.1-5",OpenGLComponents.host(reloaded));
   assertEquals(backend,reloaded.getRuntimeBackendType());
  }
 }
 @Test public void completeDualArchitectureRequiredBeforePublicationAndUninstallIsVersionScoped() throws Exception {
  File files=temp.newFolder(),a=OpenGLComponents.publishedDirectory(files,OpenGLComponents.WINED3D.get(0)),b=OpenGLComponents.publishedDirectory(files,OpenGLComponents.WINED3D.get(1));
  payload(a);payload(b);OpenGLComponents.validatePayload(a,OpenGLComponents.WINED3D.get(0));
  Files.delete(new File(a,"syswow64/wined3d.dll").toPath());
  try {OpenGLComponents.validatePayload(a,OpenGLComponents.WINED3D.get(0));fail();}catch(IOException expected){}
  new ComponentMaintenance(files).uninstall(OpenGLComponents.WINED3D.get(0));assertFalse(a.exists());assertTrue(b.isDirectory());
 }
 @Test public void virglBindingRoundTripIsFrozenAndCannotMasqueradeAsWindowsOrHost() throws Exception {
  String id=OpenGLComponents.CLIENTS.get(0),sha="a".repeat(64);
  ProotComponentBinding binding=new ProotComponentBinding(id,1,sha,"/private/versions/original","lib","/opt/games-runtime/"+id+"/lib",ProotComponentBinding.Role.VIRGL_CLIENT);
  ProotBindingSnapshot snapshot=new ProotBindingSnapshot("rootfs_hangover_11.16","rootfs-wined3d",RuntimeTranslator.HANGOVER,"",sha,Collections.singletonList(binding));
  ProotBindingStore store=new ProotBindingStore(temp.newFolder());store.write("container",snapshot);
  assertEquals(id,store.read("container").getBindings().get(0).getComponentId());
  try{new ProotComponentBinding(OpenGLComponents.DEFAULT_HOST,1,sha,"/private/versions/original","lib","/opt/games-runtime/"+OpenGLComponents.DEFAULT_HOST+"/lib",ProotComponentBinding.Role.VIRGL_CLIENT);fail();}catch(IllegalArgumentException expected){}
 }
 private RuntimeProfile profile(GameRuntimeBackendType b,String dx,Map<String,String> env){return new RuntimeProfile("game",b==GameRuntimeBackendType.ROOTFS_PROOT?"rootfs_wine_10.0":"glibc_wine_10.0",OpenGLComponents.CLIENTS.get(0),dx,"pulseaudio","1280x720","INTERMEDIATE",env,"xinput",LaunchExecutionMode.APP_SHELL,Collections.emptyMap(),b,b==GameRuntimeBackendType.ROOTFS_PROOT?"ubuntu-26.04-games-rootfs":"","container");}
 private void payload(File root)throws Exception{for(String bits:new String[]{"system32","syswow64"})for(String dll:OpenGLComponents.DLLS){File f=new File(root,bits+"/"+dll+".dll");f.getParentFile().mkdirs();byte[] a=new byte[160];a[0]='M';a[1]='Z';a[0x3c]=64;a[64]='P';a[65]='E';int m=bits.equals("system32")?0x8664:0x14c;a[68]=(byte)m;a[69]=(byte)(m>>8);Files.write(f.toPath(),a);}}
}
