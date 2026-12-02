package storysprout;

import java.io.IOException;
import java.util.Scanner;

/** Provides the Scanner menus for storytellers and local educators. */
final class ConsoleMenu {
    private final Scanner input;
    private final StoryService stories;
    private final StoryStore store;

    ConsoleMenu(Scanner input, StoryService stories, StoryStore store) {
        this.input = input;
        this.stories = stories;
        this.store = store;
    }

    /** Repeats the role menu until the user exits or stdin closes. */
    void run() {
        while (true) {
            System.out.println("\n1. Storyteller   2. Educator   0. Exit");
            String role = read("Choose a role");
            if (role.equals("0") || role.isEmpty()) return;
            switch (role) {
                case "1" -> tools(false);
                case "2" -> tools(true);
                default -> System.out.println("Choose 1, 2, or 0.");
            }
        }
    }

    private void tools(boolean educator) {
        while (true) {
            System.out.println(educator
                    ? "\n1. List stories   2. Read a story   3. Delete a story   4. Export report   0. Back"
                    : "\n1. Make a story from a sample drawing   2. Read a story   3. List stories   0. Back");
            String action = read("Choose an action");
            if (action.equals("0") || action.isEmpty()) return;
            try {
                switch (action) {
                    case "1" -> {
                        if (educator) System.out.println(store.summary());
                        else {
                            Story story = stories.create(Drawing.sample());
                            if (story.mode().equals("offline")) System.out.println(StoryService.FALLBACK);
                            print(story);
                        }
                    }
                    case "2" -> print(store.find(readId()));
                    case "3" -> {
                        if (!educator) System.out.println(store.summary());
                        else {
                            long id = readId();
                            if (read("Type YES to delete story " + id).equals("YES"))
                                System.out.println(store.delete(id) ? "Story deleted." : "Story not found.");
                        }
                    }
                    case "4" -> {
                        if (educator) System.out.println("Report saved to " + store.report().toAbsolutePath());
                        else System.out.println("Choose one of the listed actions.");
                    }
                    default -> System.out.println("Choose one of the listed actions.");
                }
            } catch (NumberFormatException ex) {
                System.out.println("Enter a whole-number story ID.");
            } catch (IOException | IllegalStateException ex) {
                System.out.println("Could not finish that action. " + ex.getMessage());
            }
        }
    }

    private long readId() { return Long.parseLong(read("Story ID")); }

    private String read(String prompt) {
        System.out.print(prompt + ": ");
        return input.hasNextLine() ? input.nextLine().strip() : "";
    }

    private void print(Story story) {
        if (story == null) {
            System.out.println("Story not found.");
            return;
        }
        System.out.println("#" + story.id() + " " + story.title() + " (" + story.subject() + ")");
        for (Scene scene : story.scenes()) System.out.println(scene.caption());
    }
}
