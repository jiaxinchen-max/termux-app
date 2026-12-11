package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import org.json.JSONArray;
import org.json.JSONObject;

/** Project-owned completed judgements. Compilation failures never produce a receipt. */
@androidx.annotation.RequiresApi(26)
public final class IdePracticeHistory {
    public static final class Problem {
        public final int id, attempts, failures, pendingAttempts;
        public final String title;
        public final File document;
        public final List<Integer> successAttempts;
        public final boolean imported;
        public final double lastPassRate;
        public boolean solved() { return !successAttempts.isEmpty(); }
        private Problem(int id, String title, File document, List<JSONObject> receipts) throws Exception {
            this.id = id; this.title = title; this.document = document;
            receipts.sort(Comparator.<JSONObject>comparingLong(value -> value.optLong("timestamp"))
                .thenComparingLong(value -> value.optLong("finishedNs")));
            List<Integer> successes = new ArrayList<>();
            int failed = 0, pending = 0;
            boolean legacy = false;
            double rate = 0;
            for (JSONObject receipt : receipts) {
                int total = receipt.getInt("total"), passed = receipt.getInt("passed");
                if (total <= 0 || passed < 0 || passed > total
                        || !(passed == total ? "accepted" : "failed").equals(receipt.getString("status")))
                    throw new IOException("Invalid challenge result for " + id);
                legacy |= receipt.optBoolean("imported");
                rate = 100.0 * passed / total;
                pending++;
                if (passed == total) { successes.add(pending); pending = 0; }
                else failed++;
            }
            attempts = receipts.size(); failures = failed; pendingAttempts = pending;
            successAttempts = Collections.unmodifiableList(successes); imported = legacy; lastPassRate = rate;
        }
    }

    public final List<Problem> problems;
    public final int solved, attempts;
    private IdePracticeHistory(List<Problem> problems) {
        this.problems = Collections.unmodifiableList(problems);
        int accepted = 0, count = 0;
        for (Problem problem : problems) { if (problem.solved()) accepted++; count += problem.attempts; }
        solved = accepted; attempts = count;
    }

    public List<Problem> unsolved() {
        List<Problem> pool = new ArrayList<>();
        for (Problem problem : problems) if (!problem.solved()) pool.add(problem);
        return pool;
    }

    public Problem draw(Random random) {
        List<Problem> pool = unsolved();
        return pool.isEmpty() ? null : pool.get(random.nextInt(pool.size()));
    }

    public static IdePracticeHistory read(File project) throws Exception {
        if (!IdePractice.isAlgorithm(project)) throw new IOException("Not an Algorithm project");
        String language = IdePractice.language(project);
        File catalog = IdeLinuxProject.inside(project, new File(project, "practice/problems.json"));
        JSONArray rows = new JSONArray(IdeLinuxProject.read(catalog, IdePractice.CATALOG_MAX_BYTES));
        List<Problem> problems = new ArrayList<>();
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject value = rows.getJSONObject(i);
            int id = value.getInt("id");
            if (id < 1 || id > 9999 || !ids.add(id)) throw new IOException("Invalid challenge catalog");
            String key = String.format(java.util.Locale.ROOT, "p%04d", id);
            List<JSONObject> receipts = new ArrayList<>();
            File folder = IdeLinuxProject.inside(project, new File(project, ".practice/history/" + key));
            File[] events = folder.listFiles((dir, name) -> name.matches("(?:[a-f0-9]{32}|legacy-[a-f0-9]{64})\\.json"));
            if (folder.exists() && events == null) throw new IOException("Cannot read challenge history");
            if (events != null) {
                // Ties retain file order; new receipts contain a nanosecond order field.
                java.util.Arrays.sort(events, Comparator.comparing(File::getName));
                for (File event : events) {
                    JSONObject receipt = new JSONObject(IdeLinuxProject.read(IdeLinuxProject.inside(project, event), 8192));
                    if (receipt.getInt("version") != 1 || !event.getName().equals(receipt.getString("attempt") + ".json"))
                        throw new IOException("Unsupported challenge history");
                    checkIdentity(receipt, id, language);
                    receipts.add(receipt);
                }
            }
            // Earlier versions kept just the latest result. Preserve that known result,
            // but never invent attempts which the previous judge did not retain.
            if (receipts.isEmpty()) {
                File legacy = IdeLinuxProject.inside(project, new File(project, ".practice/results/" + key + ".json"));
                if (legacy.isFile()) {
                    JSONObject receipt = new JSONObject(IdeLinuxProject.read(legacy, IdePractice.CATALOG_MAX_BYTES));
                    checkIdentity(receipt, id, language);
                    receipt.put("imported", true); receipts.add(receipt);
                }
            }
            problems.add(new Problem(id, value.getString("title"), IdePractice.document(project, value), receipts));
        }
        return new IdePracticeHistory(problems);
    }

    private static void checkIdentity(JSONObject receipt, int id, String language) throws Exception {
        if (receipt.getInt("problem") != id || !language.equals(receipt.getString("language")))
            throw new IOException("Challenge history belongs to another problem or language");
    }
}
