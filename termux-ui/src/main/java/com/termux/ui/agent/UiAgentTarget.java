package com.termux.ui.agent;

import com.termux.terminal.TerminalSession;
import com.termux.x11.X11SessionView;
import org.json.JSONObject;
import java.io.File;

/** Optional entity adapter implemented by UI pages, never by the model. Called on the UI thread. */
public interface UiAgentTarget {
    JSONObject agentContext() throws Exception;
    default TerminalSession agentTerminal(){return null;}
    default File agentDirectory(){return null;}
    default File agentLog(){return null;}
    default X11SessionView agentDisplay(){return null;}
    default boolean agentOpenDirectory(File directory){return false;}
}
