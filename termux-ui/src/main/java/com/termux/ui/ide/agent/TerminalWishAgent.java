package com.termux.ui.ide.agent;

import android.content.Context;

import androidx.annotation.RequiresApi;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Uses the configured Agent connection with an empty tool set. */
@RequiresApi(26)
public final class TerminalWishAgent implements AutoCloseable {
    public interface Listener {
        void reply(String answer, String command);
        void failure();
    }

    private static final IdeAgentClient.HostTools DIALOGUE = new IdeAgentClient.HostTools() {
        @Override public String pageKind() { return "terminal_wish"; }
        @Override public List<String> tools() { return Collections.emptyList(); }
        @Override public String guide() {
            return "You answer questions and suggest Bash commands for a local Android Termux terminal. "
                + "Reply in the user's language. You cannot inspect the terminal, use tools, or execute commands. "
                + "Return exactly one JSON object: {\"answer\":\"brief plain text\",\"command\":\"\"}. "
                + "Only for a command request, put exactly one Bash command line in command. "
                + "Ask for clarification when the target or intended effect is unclear. "
                + "Continuation questions may revise the previous command. Never claim execution or results.";
        }
        @Override public JSONObject execute(String tool, JSONObject args, BooleanSupplier cancelled) throws IOException {
            throw new IOException("Terminal dialogue has no tools");
        }
    };

    private final IdeAgentClient client;
    private boolean waiting;

    public TerminalWishAgent(Context context, File directory, Listener listener) throws Exception {
        client = new IdeAgentClient(context, directory, false, null, new File(directory, "dialogue"), DIALOGUE);
        client.listen(new IdeAgentClient.Listener() {
            @Override public void changed() {
                if (waiting && client.closed()) {
                    waiting = false;
                    listener.failure();
                }
            }
            @Override public void approval(JSONObject request) {
                client.approve(request.optString("id"), false);
            }
            @Override public void finished() {
                if (!waiting) return;
                waiting = false;
                String raw = client.terminalReply().trim();
                if (raw.startsWith("```json") && raw.endsWith("```"))
                    raw = raw.substring(7, raw.length() - 3).trim();
                try {
                    JSONObject response = new JSONObject(raw);
                    String answer = response.getString("answer").trim();
                    if (answer.isEmpty() || answer.length() > 3000) throw new IOException("Invalid answer");
                    String command = response.optString("command", "");
                    listener.reply(answer, allowedCommand(command) ? command.trim() : "");
                } catch (Exception invalid) {
                    listener.failure();
                }
            }
        });
    }

    static boolean allowedCommand(String command) {
        if (command.isEmpty() || command.length() > 2000) return false;
        for (int i = 0; i < command.length(); i++) {
            char ch = command.charAt(i);
            int type = Character.getType(ch);
            if (Character.isISOControl(ch) || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR) return false;
        }
        return true;
    }

    public boolean isClosed() { return client.closed(); }

    public void ask(String question) {
        waiting = true;
        client.prompt(question);
    }

    @Override public void close() {
        waiting = false;
        client.listen(null);
        client.close();
    }
}
