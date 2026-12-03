package storysprout;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.Base64;

/** Owns the in-memory history array and its UTF-8 text files. */
final class StoryStore {
    private final StoredStory[] entries = new StoredStory[1000];
    private int count;
    private long nextId = 1;
    private final Path directory;
    private final Path history;
    private final Path sequence;

    /** Stores an immutable snapshot of each accepted submission. */
    private record StoredStory(Story story, String drawing) {}

    StoryStore(Path directory) throws IOException {
        this.directory = directory;
        Files.createDirectories(directory);
        history = directory.resolve("stories.txt");
        sequence = directory.resolve("next_id.txt");
        if (Files.isRegularFile(sequence)) {
            try {
                nextId = Long.parseLong(Files.readString(sequence).strip());
                if (nextId < 1) throw new NumberFormatException("Non-positive ID");
            } catch (NumberFormatException ex) {
                throw new IOException("Invalid story ID sequence.", ex);
            }
        }
        if (Files.exists(history)) {
            try (BufferedReader input = Files.newBufferedReader(history)) {
                String row;
                while ((row = input.readLine()) != null) {
                    String[] values = row.split("\t", -1);
                    if ((values.length < 14 || (values.length > 16 && values.length != 19)) || count == entries.length)
                        throw new IOException("Invalid story history.");
                    try {
                        Scene[] scenes = new Scene[3];
                        for (int i = 0; i < scenes.length; i++) {
                            int offset = 4 + i * 3;
                            String illustration = values.length == 19 ? decode(values[16 + i]) : "";
                            scenes[i] = new Scene(decode(values[offset]), decode(values[offset + 1]),
                                    decode(values[offset + 2]), illustration);
                        }
                        long id = Long.parseLong(values[0]);
                        String language = values.length >= 15 ? decode(values[14]) : "en";
                        Vocabulary[] vocabulary = values.length >= 16 ? readVocabulary(decode(values[15])) : new Vocabulary[0];
                        Story story = new Story(id, decode(values[1]), decode(values[2]), scenes, decode(values[3]),
                                language, vocabulary);
                        entries[count++] = new StoredStory(story, decode(values[13]));
                        nextId = Math.max(nextId, id + 1);
                    } catch (IllegalArgumentException ex) {
                        throw new IOException("Could not read story history.", ex);
                    }
                }
            }
        }
    }

    /** Reserves an ID durably so deleting a story never reuses its log identifier. */
    synchronized long reserveId() throws IOException {
        long id = nextId;
        Path temporary = Files.createTempFile(directory, "sequence-", ".txt");
        try {
            Files.writeString(temporary, Long.toString(id + 1));
            Files.move(temporary, sequence, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            nextId++;
            return id;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
    synchronized boolean full() { return count == entries.length; }

    /** Saves the submission and records any AI reply before it is shown. */
    synchronized void add(StoryCreator.Result result, Drawing drawing) throws IOException {
        if (full()) throw new IllegalStateException("The story shelf is full. Ask an educator to make room.");
        Story story = result.story();
        if (!result.reply().isEmpty()) {
            Files.writeString(directory.resolve("ai_log.txt"), Instant.now() + "\t" + story.id() + "\t"
                    + Json.quote(result.reply()) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        StoredStory entry = new StoredStory(story, drawing.path());
        writeHistory(entry, -1);
        entries[count++] = entry;
    }

    /** Lists stories from newest saved to oldest. */
    synchronized String listJson() {
        StringBuilder json = new StringBuilder("[");
        for (int i = count - 1; i >= 0; i--) {
            if (i < count - 1) json.append(',');
            json.append(entries[i].story().json());
        }
        return json.append(']').toString();
    }

    synchronized Story find(long id) {
        for (int i = 0; i < count; i++) if (entries[i].story().id() == id) return entries[i].story();
        return null;
    }

    /** Returns a compact list of IDs and titles for the Scanner menu. */
    synchronized String summary() {
        if (count == 0) return "No saved stories.";
        StringBuilder list = new StringBuilder();
        for (int i = count - 1; i >= 0; i--) {
            Story story = entries[i].story();
            list.append('#').append(story.id()).append("  ").append(story.title()).append('\n');
        }
        return list.toString().stripTrailing();
    }

    /** Removes a story by ID, compacting the array after the file is saved. */
    synchronized boolean delete(long id) throws IOException {
        for (int i = 0; i < count; i++) {
            if (entries[i].story().id() != id) continue;
            writeHistory(null, i);
            for (int j = i; j < count - 1; j++) entries[j] = entries[j + 1];
            entries[--count] = null;
            return true;
        }
        return false;
    }

    /** Exports a readable history with each scene's full caption. */
    synchronized Path report() throws IOException {
        Path path = directory.resolve("story_report.txt");
        try (BufferedWriter writer = Files.newBufferedWriter(path)) {
            writer.write("StorySprout report — " + Instant.now() + "\nStories: " + count + "\n");
            for (int i = 0; i < count; i++) {
                Story story = entries[i].story();
                writer.write("\n#" + story.id() + " " + story.title() + " [" + story.mode() + "]\n");
                writer.write("Drawing: " + story.subject() + "\n");
                for (Scene scene : story.scenes()) writer.write("  " + scene.caption() + "\n");
            }
        }
        return path;
    }

    /** Writes a complete replacement before publishing it as the history file. */
    private void writeHistory(StoredStory addition, int skip) throws IOException {
        Path temporary = Files.createTempFile(directory, "stories-", ".txt");
        try {
            try (BufferedWriter out = Files.newBufferedWriter(temporary)) {
                for (int i = 0; i < count; i++) if (i != skip) writeRow(out, entries[i]);
                if (addition != null) writeRow(out, addition);
            }
            Files.move(temporary, history, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void writeRow(BufferedWriter out, StoredStory entry) throws IOException {
        Story story = entry.story();
        out.write(Long.toString(story.id()));
        for (String value : new String[]{story.title(), story.subject(), story.mode()}) out.write("\t" + encode(value));
        for (Scene scene : story.scenes()) {
            for (String value : new String[]{scene.setting(), scene.symbol(), scene.caption()}) out.write("\t" + encode(value));
        }
        out.write("\t" + encode(entry.drawing()));
        out.write("\t" + encode(story.language()));
        StringBuilder glossary = new StringBuilder();
        for (Vocabulary entryWord : story.vocabulary()) {
            if (!glossary.isEmpty()) glossary.append('\n');
            glossary.append(String.join("\t", entryWord.word(), entryWord.definition(), entryWord.english(),
                    entryWord.malay(), entryWord.chinese()));
        }
        out.write("\t" + encode(glossary.toString()));
        boolean hasDescriptions = false;
        for (Scene scene : story.scenes()) {
            if (!scene.illustration().isEmpty()) hasDescriptions = true;
        }
        if (hasDescriptions) {
            for (Scene scene : story.scenes()) out.write("\t" + encode(scene.illustration()));
        }
        out.newLine();
    }

    /** Decodes the optional glossary column used by newly saved stories. */
    private Vocabulary[] readVocabulary(String glossary) {
        if (glossary.isEmpty()) return new Vocabulary[0];
        String[] rows = glossary.split("\n", -1);
        Vocabulary[] entries = new Vocabulary[rows.length];
        for (int i = 0; i < rows.length; i++) {
            String[] fields = rows[i].split("\t", -1);
            if (fields.length != 5) throw new IllegalArgumentException("Invalid vocabulary entry.");
            entries[i] = new Vocabulary(fields[0], fields[1], fields[2], fields[3], fields[4]);
        }
        return entries;
    }

    private String encode(String text) { return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)); }
    private String decode(String text) { return new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8); }
}
