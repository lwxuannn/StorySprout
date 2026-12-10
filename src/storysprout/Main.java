package storysprout;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;

/** Starts the local app with the course menu or in browser-only mode. */
public final class Main {
    public static void main(String[] args) {
        boolean webOnly = args.length > 0 && args[0].equals("--web");
        int port = 8080;
        try {
            String hostedPort = System.getenv("PORT");
            if (args.length > 1) port = Integer.parseInt(args[1]);
            else if (webOnly && hostedPort != null) port = Integer.parseInt(hostedPort);
            if (port < 0 || port > 65535) throw new IllegalArgumentException("Port must be 0–65535. Use 0 to select a free port.");
            StoryStore store = new StoryStore(Path.of("data"));
            StoryService stories = new StoryService(store, configPath());
            String bindHost = webOnly && hostedPort != null ? "0.0.0.0" : "127.0.0.1";
            try (WebServer server = new WebServer(bindHost, port, stories, store)) {
                String url = "http://127.0.0.1:" + server.port() + "/";
                System.out.println("StorySprout is ready at " + url);
                if (args.length > 2 && args[2].equals("--open")) openBrowser(url);
                if (webOnly) new CountDownLatch(1).await();
                else {
                    try (Scanner scanner = new Scanner(System.in)) {
                        new ConsoleMenu(scanner, stories, store).run();
                    }
                }
            }
        } catch (IOException | IllegalArgumentException ex) {
            System.err.println("Could not start StorySprout. " + ex.getMessage());
            System.exit(1);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** Reuses the configured extracted copy when this project folder has no key file. */
    static Path configPath() {
        Path local = Path.of("config.txt");
        Path extracted = Path.of("StorySprout");
        Path nested = extracted.resolve(local);
        if (!Files.isRegularFile(local) && Files.isRegularFile(nested)
                && Files.isRegularFile(extracted.resolve("Open StorySprout.cmd"))) {
            return nested;
        }
        return local;
    }

    /** Opens the default browser after the local HTTP server starts. */
    private static void openBrowser(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (IOException | UnsupportedOperationException ex) {
            System.err.println("Open this address in Chrome or Edge: " + url);
        }
    }
}
