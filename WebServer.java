package storysprout;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serves the browser UI and same-origin story API on the local computer. */
final class WebServer implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final StoryService stories;
    private final StoryStore store;

    WebServer(int port, StoryService stories, StoryStore store) throws IOException {
        this.stories = stories;
        this.store = store;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 16);
        server.createContext("/", this::handle);
        server.setExecutor(workers);
        server.start();
    }

    int port() { return server.getAddress().getPort(); }

    private void handle(HttpExchange request) throws IOException {
        try (request) {
            try {
                String path = request.getRequestURI().getPath();
                String method = request.getRequestMethod();
                if (method.equals("GET")) {
                    switch (path) {
                        case "/" -> staticFile(request, "index.html", "text/html");
                        case "/style.css" -> staticFile(request, "style.css", "text/css");
                        case "/art/papercraft.jpg" -> handAsset(request, path, "image/jpeg");
                        case "/app.js" -> staticFile(request, "app.js", "text/javascript");
                        case "/voice/story-buddy.js" -> staticFile(request, "voice/story-buddy.js", "text/javascript");
                        case "/voice/espeak-ng.js" -> handAsset(request, path, "text/javascript");
                        case "/voice/espeak-ng.wasm" -> handAsset(request, path, "application/wasm");
                        case "/hand/vision_bundle.mjs", "/hand/wasm/vision_wasm_internal.js",
                             "/hand/wasm/vision_wasm_nosimd_internal.js" -> handAsset(request, path, "text/javascript");
                        case "/hand/wasm/vision_wasm_internal.wasm", "/hand/wasm/vision_wasm_nosimd_internal.wasm" ->
                                handAsset(request, path, "application/wasm");
                        case "/hand/hand_landmarker.task" -> handAsset(request, path, "application/octet-stream");
                        case "/api/stories" -> json(request, 200, store.listJson());
                        case "/api/sample" -> json(request, 200, stories.sample().json());
                        default -> error(request, 404, "That page was not found.");
                    }
                } else if (method.equals("POST") && path.equals("/api/speak")) {
                    speak(request);
                } else if (method.equals("POST") && path.equals("/api/stories")) {
                    String origin = request.getRequestHeaders().getFirst("Origin");
                    String host = request.getRequestHeaders().getFirst("Host");
                    if (origin != null && !origin.equals("http://" + host)) {
                        error(request, 403, "Open StorySprout directly to make a story.");
                        return;
                    }
                    byte[] input = request.getRequestBody().readNBytes(100001);
                    if (input.length > 100000) {
                        error(request, 413, "This drawing is too large. Try a smaller one.");
                        return;
                    }
                    Drawing drawing = new Drawing(new String(input, StandardCharsets.UTF_8));
                    Story story = stories.create(drawing);
                    String notice = story.mode().equals("offline") ? StoryService.FALLBACK : "";
                    json(request, 201, "{\"story\":" + story.json() + ",\"notice\":" + Json.quote(notice) + "}");
                } else {
                    error(request, 405, "This action is unavailable.");
                }
            } catch (InvalidDrawingException ex) {
                error(request, 400, ex.getMessage());
            } catch (IllegalStateException ex) {
                error(request, 409, ex.getMessage());
            } catch (IOException ex) {
                if (request.getResponseCode() == -1) error(request, 500, "The story could not be saved. Please try again.");
            }
        }
    }

    /** Reads a short same-origin transcript and returns the narrated WAV as base64. */
    private void speak(HttpExchange request) throws IOException {
        String origin = request.getRequestHeaders().getFirst("Origin");
        String host = request.getRequestHeaders().getFirst("Host");
        String type = request.getRequestHeaders().getFirst("Content-Type");
        if ((origin != null && !origin.equals("http://" + host))
                || type == null || !type.split(";", 2)[0].strip().equalsIgnoreCase("application/json")) {
            error(request, 403, "Open StorySprout directly to read aloud.");
            return;
        }
        byte[] input = request.getRequestBody().readNBytes(12001);
        if (input.length > 12000) {
            error(request, 413, "The narration request is too long.");
            return;
        }
        String text;
        try {
            text = Json.read(new String(input, StandardCharsets.UTF_8), "text").strip();
            if (text.isEmpty() || text.length() > 2000) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            error(request, 400, "Choose a short story passage to read aloud.");
            return;
        }
        try {
            String wav = new AIHelper(Main.configPath(), null).ask(text);
            json(request, 200, "{\"mimeType\":\"audio/wav\",\"audioBase64\":" + Json.quote(wav) + "}");
        } catch (AIServiceException ex) {
            System.err.println(ex.getMessage());
            error(request, 503, "Online narration is unavailable.");
        }
    }

    private void staticFile(HttpExchange request, String name, String type) throws IOException {
        String contents = Files.readString(Path.of("web", name));
        respond(request, 200, type, contents);
    }

    private void error(HttpExchange request, int status, String message) throws IOException {
        json(request, status, "{\"error\":" + Json.quote(message) + "}");
    }

    private void handAsset(HttpExchange request, String path, String type) throws IOException {
        Path file = Path.of("web", path.substring(1));
        request.getResponseHeaders().set("Content-Type", type);
        request.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        request.getResponseHeaders().set("Cache-Control", "no-cache");
        request.sendResponseHeaders(200, Files.size(file));
        Files.copy(file, request.getResponseBody());
    }

    private void json(HttpExchange request, int status, String body) throws IOException {
        respond(request, status, "application/json", body);
    }

    private void respond(HttpExchange request, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        request.getResponseHeaders().set("Content-Type", type + "; charset=UTF-8");
        request.getResponseHeaders().set("Cache-Control", "no-store");
        request.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        request.getResponseHeaders().set("Content-Security-Policy",
                "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self'; "
                        + "media-src 'self' blob:; frame-ancestors 'none'; base-uri 'none'");
        request.sendResponseHeaders(status, bytes.length);
        request.getResponseBody().write(bytes);
    }

    @Override
    public void close() {
        server.stop(1);
        workers.shutdownNow();
    }
}
