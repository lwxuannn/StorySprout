package storysprout;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Locale;

/** The only class that communicates with the AI provider. */
final class AIHelper {
    private final Path config;
    private final String image;

    AIHelper(Path config, String image) {
        this.config = config;
        this.image = image;
    }

    /** Sends one prompt with the rendered drawing and returns the reply text. */
    public String ask(String prompt) throws AIServiceException {
        try {
            if (!Files.isRegularFile(config)) throw new AIServiceException("API key is missing.");
            String configText = Files.readString(config);
            if (configText.startsWith("\uFEFF")) configText = configText.substring(1);
            String[] settings = configText.split("\\R");
            if (image == null) return speak(prompt, settings);
            String provider = setting(settings, "AI_PROVIDER", "openai").toLowerCase(Locale.ROOT);
            String endpoint;
            String defaultModel;
            String options;
            switch (provider) {
                case "openai" -> {
                    endpoint = "https://api.openai.com/v1/chat/completions";
                    defaultModel = "gpt-4.1-mini";
                    options = ",\"max_completion_tokens\":900,\"response_format\":{\"type\":\"json_object\"},";
                }
                case "ilmu" -> {
                    endpoint = "https://api.ilmu.ai/v1/chat/completions";
                    defaultModel = "ilmu-glm-5.3";
                    options = ",\"max_tokens\":4096,\"stream\":false,";
                }
                case "gemini" -> {
                    endpoint = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
                    defaultModel = "gemini-3.1-flash-lite";
                    options = ",\"max_tokens\":2048,\"reasoning_effort\":\"minimal\","
                            + "\"response_format\":{\"type\":\"json_object\"},";
                }
                default -> throw new AIServiceException("AI_PROVIDER must be openai, ilmu, or gemini.");
            }
            String prefix = provider.toUpperCase(Locale.ROOT);
            String key = setting(settings, prefix + "_API_KEY", "");
            String model = setting(settings, prefix + "_MODEL", defaultModel);
            if (key.isBlank() || key.equals("PASTE_KEY_HERE")) throw new AIServiceException("API key is missing.");
            String storyRequest = options
                    + "\"messages\":[{\"role\":\"user\",\"content\":["
                    + "{\"type\":\"text\",\"text\":" + Json.quote(prompt) + "},"
                    + "{\"type\":\"image_url\",\"image_url\":{\"url\":" + Json.quote(image) + "}}]}]}";
            int readTimeout = provider.equals("openai") ? 25000 : 75000;
            String reply = send(endpoint, prefix, key, payload(model, storyRequest), readTimeout, provider.equals("gemini"));
            if (reply != null) return reply;
            String backupModel = setting(settings, "GEMINI_FALLBACK_MODEL", model);
            if (backupModel.isBlank()) backupModel = model;
            Thread.sleep(1500);
            return send(endpoint, prefix, key, payload(backupModel, storyRequest), readTimeout, false);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AIServiceException("Story generation was interrupted.", ex);
        } catch (IOException | IllegalArgumentException ex) {
            throw new AIServiceException("The AI service could not complete the story.", ex);
        }
    }

    private byte[] payload(String model, String storyRequest) {
        return ("{\"model\":" + Json.quote(model) + storyRequest).getBytes(StandardCharsets.UTF_8);
    }

    /** Requests a WAV rendition of the transcript using the configured Gemini key. */
    private String speak(String text, String[] settings) throws IOException, AIServiceException {
        String key = setting(settings, "GEMINI_API_KEY", "");
        if (key.isBlank() || key.equals("PASTE_KEY_HERE"))
            throw new AIServiceException("Gemini narration is unavailable.");
        String body = "{\"model\":\"gemini-3.8-flash-lite-tts\",\"input\":[{\"type\":\"user_input\","
                + "\"content\":[{\"type\":\"text\",\"text\":" + Json.quote(text)
                + ",\"annotations\":[{\"type\":\"speech_metadata\","
                + "\"style\":\"Playful, gentle storybook reading with clear words and easy pauses.\"}]}]}],"
                + "\"response_format\":{\"type\":\"audio\"},\"generation_config\":{\"speech_config\":[{\"voice\":\"Leda\"}]}}";
        HttpURLConnection connection = (HttpURLConnection) URI.create(
                "https://generativelanguage.googleapis.com/v1beta/interactions").toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("x-goog-api-key", key);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            if (status != 200) throw new AIServiceException("Gemini narration returned HTTP " + status + ".");
            try (InputStream in = connection.getInputStream()) {
                String response = new String(in.readNBytes(8_000_001), StandardCharsets.UTF_8);
                String audio = Json.read(response, "data");
                if (!audio.startsWith("UklGR")) throw new AIServiceException("Gemini did not return WAV audio.");
                return audio;
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Sends one request. A retryable 503 returns null after closing the connection. */
    private String send(String endpoint, String provider, String key, byte[] payload, int readTimeout,
                        boolean retryUnavailable) throws IOException, AIServiceException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(endpoint).toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(readTimeout);
            connection.setRequestProperty("Authorization", "Bearer " + key);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }
            int status = connection.getResponseCode();
            if (status == 503 && retryUnavailable) return null;
            if (status != 200) throw new AIServiceException(provider + " returned HTTP " + status + ".");
            try (InputStream in = connection.getInputStream()) {
                String response = new String(in.readNBytes(100000), StandardCharsets.UTF_8);
                int message = response.indexOf("\"message\"");
                if (message < 0) throw new AIServiceException("The AI reply was incomplete.");
                return Json.read(response.substring(message), "content");
            }
        } finally {
            connection.disconnect();
        }
    }

    /** Reads a setting without exposing its value in logs. */
    private String setting(String[] lines, String name, String fallback) {
        String prefix = name + "=";
        for (String line : lines) {
            String trimmed = line.strip();
            if (trimmed.startsWith(prefix)) return trimmed.substring(prefix.length()).strip();
        }
        return fallback;
    }
}
