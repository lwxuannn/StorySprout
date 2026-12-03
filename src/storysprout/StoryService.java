package storysprout;

import java.io.IOException;
import java.nio.file.Path;

/** Validates submissions, chooses a story strategy, and saves completed stories. */
final class StoryService {
    static final String FALLBACK = "AI is unavailable right now. Here is an offline story to enjoy.";
    private final StoryStore store;
    private final StoryCreator vision;
    private final OfflineStoryCreator offline = new OfflineStoryCreator();

    StoryService(StoryStore store, Path config) {
        this.store = store;
        vision = new VisionStoryCreator(config);
    }

    /** Keeps the story workflow working when the AI call fails. */
    Story create(Drawing drawing) throws IOException {
        if (store.full()) throw new IllegalStateException("The story shelf is full. Ask an educator to make room.");
        long id = store.reserveId();
        StoryCreator.Result result;
        try {
            result = vision.create(id, drawing);
        } catch (AIServiceException ex) {
            System.err.println("Story " + id + ": " + ex.getMessage());
            result = offline.create(id, drawing);
        }
        store.add(result, drawing);
        return result.story();
    }

    Story sample() { return offline.sample(); }
}
