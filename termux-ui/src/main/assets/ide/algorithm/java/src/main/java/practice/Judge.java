package practice;

import com.google.gson.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class Judge {
    private Judge() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--case")) {
            String selected = System.getenv("IDE_PRACTICE_ID");
            if (selected == null) selected = Files.readString(Path.of(".practice/active"), StandardCharsets.UTF_8).trim();
            if (!selected.matches("p[0-9]{4}")) throw new IllegalArgumentException("Invalid challenge");
            JsonArray input = JsonParser.parseReader(new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8)).getAsJsonArray();
            JsonObject problem = null;
            for (JsonElement item : JsonParser.parseString(Files.readString(Path.of("practice/problems.json"), StandardCharsets.UTF_8)).getAsJsonArray())
                if (String.format(java.util.Locale.ROOT,"p%04d",item.getAsJsonObject().get("id").getAsInt()).equals(selected)) problem=item.getAsJsonObject();
            if (problem==null) throw new IllegalArgumentException("Unknown challenge");
            java.io.PrintStream output = System.out;
            output.println("@ALGORITHM_READY@");
            output.flush();
            System.setOut(System.err);
            JsonElement answer;
            try {
                answer = Codec.run(selected, problem, input);
            } catch (InvocationTargetException error) {
                error.getCause().printStackTrace();
                System.exit(1);
                return;
            }
            output.println("\n@ALGORITHM_RESULT@" + IO.GSON.toJson(answer));
            return;
        }
        List<String> command = new ArrayList<>(Arrays.asList(
            "python3", "practice/judge.py", Path.of(System.getProperty("java.home"), "bin/java").toString(),
            "-Xmx128m", "-cp", System.getProperty("java.class.path"), Judge.class.getName()));
        Process process = new ProcessBuilder(command).inheritIO().start();
        try { System.exit(process.waitFor()); }
        finally { if (process.isAlive()) process.destroyForcibly().waitFor(); }
    }
}
