package com.termux.ui.ide.agent;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Device-local configuration; the API key is encrypted with a non-exportable Android Keystore key. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentSettings {
    private static final String ALIAS = "termux.ide.agent.credentials.v1";
    public final String baseUrl, model, apiKey, reasoningLevel, reasoningFormat, mode, connectionId;
    public static final List<String> MODES=Collections.unmodifiableList(Arrays.asList("manual","accept_edits","auto","plan"));
    public static final List<String> REASONING_LEVELS=Collections.unmodifiableList(Arrays.asList("default","off","minimal","low","medium","high","xhigh"));
    public static final List<String> REASONING_FORMATS=Collections.unmodifiableList(Arrays.asList("reasoning_effort","qwen","qwen-chat-template"));
    public static List<String> reasoningLevels(String format){return "reasoning_effort".equals(format)?REASONING_LEVELS:Arrays.asList("default","off","high");}
    public final int maxTokens, taskTimeoutSeconds, apiTimeoutSeconds, thinkingTimeoutSeconds, contextWindow, contextTriggerTokens;
    public static final int MAX_MODELS=1000;
    public static final List<String> TOOL_NAMES = Collections.unmodifiableList(Arrays.asList(
        "read", "ls", "find", "grep", "write", "edit", "bash", "memory", "update_plan", "ide_status", "ide_build", "ide_run", "ide_debug", "ide_logs", "ide_wait", "subagent", "ide_screenshot", "ide_input", "ui_context", "ui_logs", "ui_terminal", "ui_files", "ui_control", "ui_screenshot", "ui_input"));
    public final List<String> models, tools;

    private IdeAgentSettings() { this("", "", "", 0, Collections.emptyList(), TOOL_NAMES,"default","reasoning_effort","manual","",0,0,0,131072,-1); }
    private IdeAgentSettings(String url, String model, String key, int tokens, Collection<String> models, Collection<String> tools, String level, String format, String mode, String connectionId, int taskTimeoutSeconds, int apiTimeoutSeconds, int thinkingTimeoutSeconds, int contextWindow, int contextTriggerTokens) {
        validateContext(contextWindow,contextTriggerTokens);this.contextWindow=contextWindow;this.contextTriggerTokens=contextTriggerTokens;
        if(taskTimeoutSeconds<0||apiTimeoutSeconds<0||thinkingTimeoutSeconds<0)throw new IllegalArgumentException("超时时间应为正整数，或留空不限制");
        this.taskTimeoutSeconds=taskTimeoutSeconds;this.apiTimeoutSeconds=apiTimeoutSeconds;this.thinkingTimeoutSeconds=thinkingTimeoutSeconds;
        this.connectionId=connectionId;
        if(!REASONING_FORMATS.contains(format)||!reasoningLevels(format).contains(level))throw new IllegalArgumentException("思考级别或协议无效");
        if(!MODES.contains(mode))throw new IllegalArgumentException("运行模式无效");this.mode=mode;
        this.reasoningLevel=level;this.reasoningFormat=format;
        this.baseUrl=url; this.model=model; this.apiKey=key; this.maxTokens=tokens;
        LinkedHashSet<String> choices=new LinkedHashSet<>();
        if(!model.isEmpty())choices.add(model);
        for(String value:models){String id=value.trim();if(id.isEmpty())continue;if(!validModelId(id))throw new IllegalArgumentException("模型 ID 无效");choices.add(id);}
        if(choices.size()>MAX_MODELS)throw new IllegalArgumentException("最多保存 "+MAX_MODELS+" 个模型");
        this.models=Collections.unmodifiableList(new ArrayList<>(choices));
        if(!TOOL_NAMES.containsAll(tools))throw new IllegalArgumentException("未知工具");
        LinkedHashSet<String> allowed=new LinkedHashSet<>(tools);
        this.tools=Collections.unmodifiableList(new ArrayList<>(allowed));
    }
    public IdeAgentSettings withChoices(Collection<String> models, Collection<String> tools) {
        return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,connectionId,taskTimeoutSeconds,apiTimeoutSeconds,thinkingTimeoutSeconds,contextWindow,contextTriggerTokens);
    }
    /** Applied only by the user's explicit preset choice; no implicit reasoning downgrade. */
    public IdeAgentSettings withGuiTools(boolean lightweight) {
        IdeAgentSettings selected=withChoices(models,Arrays.asList("ide_status","ide_run","ide_logs","ide_screenshot","ide_input"));
        return lightweight?selected.withReasoning("reasoning_effort".equals(reasoningFormat)?"low":"off",reasoningFormat):selected;
    }
    public IdeAgentSettings withModel(String selected) {
        if(!models.contains(selected))throw new IllegalArgumentException("请先添加模型");
        return new IdeAgentSettings(baseUrl,selected,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,connectionId,taskTimeoutSeconds,apiTimeoutSeconds,thinkingTimeoutSeconds,contextWindow,contextTriggerTokens);
    }
    public IdeAgentSettings withReasoning(String level,String format){
        return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,level,format,mode,connectionId,taskTimeoutSeconds,apiTimeoutSeconds,thinkingTimeoutSeconds,contextWindow,contextTriggerTokens);
    }
    public IdeAgentSettings withMode(String mode){return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,connectionId,taskTimeoutSeconds,apiTimeoutSeconds,thinkingTimeoutSeconds,contextWindow,contextTriggerTokens);}
    private static List<String> strings(JSONArray values, List<String> fallback) {
        if(values==null)return fallback;
        List<String> result=new ArrayList<>();for(int i=0;i<values.length();i++)result.add(values.optString(i));return result;
    }
    public IdeAgentSettings withTimeouts(int taskSeconds,int apiSeconds){return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,connectionId,taskSeconds,apiSeconds,thinkingTimeoutSeconds,contextWindow,contextTriggerTokens);}
    public IdeAgentSettings withThinkingTimeout(int seconds){return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,connectionId,taskTimeoutSeconds,apiTimeoutSeconds,seconds,contextWindow,contextTriggerTokens);}
    public IdeAgentSettings withContext(int window,int trigger){if(maxTokens>=window)throw new IllegalArgumentException("输出上限必须小于模型上下文窗口");return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,connectionId,taskTimeoutSeconds,apiTimeoutSeconds,thinkingTimeoutSeconds,window,trigger);}
    IdeAgentSettings withDetectedContextWindow(int window){
        return window==0?this:withContext(window,contextTriggerTokens>0?Math.min(contextTriggerTokens,window):contextTriggerTokens);
    }
    private static void validateContext(int window,int trigger){
        if(window<8192||window>2097152||trigger< -1||trigger>window)throw new IllegalArgumentException("模型窗口应为 8192～2097152，整理阈值应为自动或 0～窗口");
    }
    public static IdeAgentSettings unconfigured() { return new IdeAgentSettings(); }
    public boolean configured() { return !baseUrl.isEmpty() && !model.isEmpty() && !apiKey.isEmpty(); }

    public IdeAgentSettings(String url, String model, String key, int tokens) {
        String normalized=normalizeBaseUrl(url);
        if (!validModelId(model.trim()) || key.length() > 4096 || key.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("模型或密钥无效");
        if (tokens < 0) throw new IllegalArgumentException("输出上限应为正整数，或留空使用服务端默认");
        this.contextWindow=131072;this.contextTriggerTokens=-1;validateContext(contextWindow,contextTriggerTokens);
        this.connectionId="";this.taskTimeoutSeconds=0;this.apiTimeoutSeconds=0;this.thinkingTimeoutSeconds=0;
        this.baseUrl = normalized; this.model = model.trim(); this.apiKey = key.trim(); this.maxTokens = tokens;
        this.models=Collections.singletonList(this.model); this.tools=TOOL_NAMES;this.reasoningLevel="default";this.reasoningFormat="reasoning_effort";this.mode="manual";
    }
    public static boolean validModelId(String model) {
        return model!=null&&!model.trim().isEmpty()&&model.length()<=200&&!model.chars().anyMatch(Character::isISOControl);
    }
    public static String normalizeBaseUrl(String url) {
        String normalized = url.trim().replaceAll("/+$", "");
        if (normalized.endsWith("/chat/completions")) normalized = normalized.substring(0, normalized.length() - 17);
        URI uri;
        try { uri = URI.create(normalized); } catch (IllegalArgumentException e) { throw new IllegalArgumentException("API 地址无效"); }
        if ((!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getRawUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("API 地址必须为不含凭据的 HTTP(S) 地址");
        return normalized;
    }
    public static IdeAgentSettings load(Context context) throws Exception {return IdeAgentConnections.load(context).active();}
    IdeAgentSettings withConnection(String id){return new IdeAgentSettings(baseUrl,model,apiKey,maxTokens,models,tools,reasoningLevel,reasoningFormat,mode,id,taskTimeoutSeconds,apiTimeoutSeconds,thinkingTimeoutSeconds,contextWindow,contextTriggerTokens);}
    static IdeAgentSettings decode(JSONObject json)throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(json.getString("iv"), Base64.NO_WRAP)));
        String secret = new String(cipher.doFinal(Base64.decode(json.getString("credential"), Base64.NO_WRAP)), StandardCharsets.UTF_8);
        IdeAgentSettings result=json.optString("baseUrl").isEmpty()?unconfigured():new IdeAgentSettings(json.getString("baseUrl"), json.getString("model"), secret, outputLimit(json));
        List<String> enabled=toolChoices(json);
        return result.withChoices(strings(json.optJSONArray("models"),result.models),enabled).withReasoning(json.optString("reasoningLevel","default"),json.optString("reasoningFormat","reasoning_effort")).withMode(json.optString("mode","manual")).withTimeouts(json.optInt("taskTimeoutSeconds",0),json.optInt("apiTimeoutSeconds",0)).withThinkingTimeout(json.optInt("thinkingTimeoutSeconds",0)).withContext(json.optInt("contextWindow",131072),contextTrigger(json));
    }
    static List<String> toolChoices(JSONObject json) {
        List<String> enabled=strings(json.optJSONArray("tools"),TOOL_NAMES);
        // Historical default migrations must not grant the newly introduced input capability.
        List<String> legacyDefaults=new ArrayList<>(TOOL_NAMES);legacyDefaults.removeAll(Arrays.asList("ide_input", "ui_input"));
        if(json.optInt("toolSchemaVersion",1)<2&&new HashSet<>(enabled).equals(new HashSet<>(TOOL_NAMES.subList(0,9))))enabled=legacyDefaults;
        if(json.optInt("toolSchemaVersion",1)<3&&new HashSet<>(enabled).equals(new HashSet<>(TOOL_NAMES.subList(0,16))))enabled=legacyDefaults;
        if(json.optInt("toolSchemaVersion",1)<4&&new HashSet<>(enabled).equals(new HashSet<>(TOOL_NAMES.subList(0,17))))enabled=legacyDefaults;
        return enabled;
    }
    public void save(Context context) throws Exception {IdeAgentConnections.saveActive(context,this);}
    JSONObject encode() throws Exception {
        if (!configured() && !(baseUrl.isEmpty() && model.isEmpty() && apiKey.isEmpty())) throw new IllegalArgumentException("请填写 API 地址、模型和密钥");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key());
        JSONObject json = new JSONObject().put("toolSchemaVersion",4).put("outputLimitVersion",1).put("contextPolicyVersion",1).put("baseUrl", baseUrl).put("model", model).put("maxTokens", maxTokens).put("taskTimeoutSeconds",taskTimeoutSeconds).put("apiTimeoutSeconds",apiTimeoutSeconds).put("thinkingTimeoutSeconds",thinkingTimeoutSeconds).put("contextWindow",contextWindow).put("contextTriggerTokens",contextTriggerTokens)
            .put("models",new JSONArray(models)).put("tools",new JSONArray(tools)).put("reasoningLevel",reasoningLevel).put("reasoningFormat",reasoningFormat).put("mode",mode)
            .put("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
            .put("credential", Base64.encodeToString(cipher.doFinal(apiKey.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP));
        return json;
    }
    public static void clear(Context context) throws Exception {
        file(context).delete();
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS);
    }
    static int outputLimit(JSONObject json){int value=json.optInt("maxTokens",0);return json.optInt("outputLimitVersion",0)==0&&value==8192?0:value;}
    static int contextTrigger(JSONObject json){
        int value=json.optInt("contextTriggerTokens",-1);
        return json.optInt("contextPolicyVersion",0)==0&&value==32768?-1:value;
    }
    static AtomicFile file(Context context) { return new AtomicFile(new File(context.getNoBackupFilesDir(), "ide-agent-settings.json")); }
    private static synchronized SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    public JSONObject wire() throws Exception {
        return new JSONObject().put("baseUrl", baseUrl).put("model", model).put("apiKey", apiKey).put("maxTokens", maxTokens).put("taskTimeoutSeconds",taskTimeoutSeconds).put("apiTimeoutSeconds",apiTimeoutSeconds).put("thinkingTimeoutSeconds",thinkingTimeoutSeconds).put("contextWindow",contextWindow).put("contextTriggerTokens",contextTriggerTokens).put("tools",new JSONArray(tools)).put("reasoningLevel",reasoningLevel).put("reasoningFormat",reasoningFormat).put("mode",mode);
    }
}
