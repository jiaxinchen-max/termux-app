package com.termux.ui.activity;

import com.termux.ui.ide.agent.IdeAgentSettings;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Stable page/entity identity, independent of an Activity instance or current file directory. */
final class UiAgentScope {
    final String kind,id,entity,directory;
    final List<String> tools;
    private UiAgentScope(String kind,String page,String entity,String directory){
        this.kind=kind;this.entity=entity;this.directory=directory;id=kind+":"+page+":"+entity;
        List<String> names=new ArrayList<>();
        if(!kind.equals("settings")&&!kind.equals("help"))names.addAll(Arrays.asList("read","ls","find","grep","write","edit","bash","subagent"));
        names.addAll(Arrays.asList("memory","update_plan","ui_context"));
        if(kind.equals("terminal"))names.add("ui_terminal");
        if(kind.equals("files"))names.addAll(Arrays.asList("ui_files","ui_control"));
        if(kind.equals("wine")||kind.equals("desktop"))names.addAll(Arrays.asList("ui_logs","ui_control","ui_screenshot"));
        if(page.equals("GameSessionActivity")||page.equals("DesktopSessionActivity"))names.add("ui_input");
        names.retainAll(IdeAgentSettings.TOOL_NAMES);tools=Collections.unmodifiableList(names);
    }
    static UiAgentScope of(JSONObject context){
        String page=context.optString("page"),kind=context.optString("kind"),entity="";
        if(kind.equals("terminal")||page.equals("TermuxActivity")){kind="terminal";entity=context.optString("target_id");}
        else if(page.equals("GameFileManagerActivity"))kind="files";
        else if(page.startsWith("Desktop")||kind.equals("desktop")){kind="desktop";entity=context.optString("desktop_id");}
        else if(page.equals("LocalGamesActivity"))kind=kind.equals("settings")?"settings":"wine";
        else if(page.startsWith("Game")||kind.equals("wine")){kind="wine";entity=context.optString("game_id",context.optString("task_id"));}
        else kind="help";
        return new UiAgentScope(kind,page,entity,context.optString("directory"));
    }
    String storageKey(){try{StringBuilder out=new StringBuilder();for(byte value:MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8)))out.append(String.format(Locale.ROOT,"%02x",value&255));return out.toString();}catch(Exception impossible){throw new IllegalStateException(impossible);}}
    boolean runtimeRepair(String action){return (kind.equals("wine")||kind.equals("desktop"))&&Arrays.asList("runtime_plan","runtime_apply","runtime_status").contains(action);}
    boolean control(String action){return runtimeRepair(action)||kind.equals("wine")&&action.startsWith("wine_")||kind.equals("desktop")&&action.startsWith("desktop_")||kind.equals("files")&&action.equals("open_directory");}
    String guide(){
        String task=kind.equals("terminal")?"只处理当前终端会话的自然语言任务，先读终端状态，再按权限输入并核对结果。":kind.equals("files")?"只处理文件浏览页面的查找和文件操作，以绑定目录为准。":kind.equals("wine")?"只诊断和配置此 Wine 页面中的 Windows 程序、容器和 Wine 运行环境。":kind.equals("desktop")?"只诊断和配置此桌面页面中的桌面发行版、显示和运行环境。":"只解释当前应用设置或当前页面，不操作终端、文件、Wine 或桌面。";
        return "当前页面 Agent："+kind+"。"+task+"本页会话、记忆、工具和运行选项与其他页面完全隔离，不继承其他页的任务和上下文。先用 ui_context 读取本页实际实体 ID。页面切换会停止本页 Agent，回到本页可恢复本页记录。运行平台为 Android/Termux/Bionic；Shell 在 Termux HOME 执行，其他目录必须显式 cd。不要混用 Wine GLIBC/RootFS 或桌面 Native/Proot 环境。提交命令或启动请求不等于成功，必须核实状态和日志；不能删除或重置数据来冒充修复。"+
            (kind.equals("wine")||kind.equals("desktop")?"修复受管运行环境请用 ui_control 的 runtime_plan、runtime_apply、runtime_status，用户批准后才能应用。":"");
    }
}
