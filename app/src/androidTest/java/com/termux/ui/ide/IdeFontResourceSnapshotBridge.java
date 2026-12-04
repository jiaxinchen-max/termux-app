package com.termux.ui.ide;
import java.io.File;
import org.json.JSONObject;
public final class IdeFontResourceSnapshotBridge { public static JSONObject snapshot(File project,File layout)throws Exception{return IdeLayoutSourceSets.singleRootSnapshot(project,layout);} }
