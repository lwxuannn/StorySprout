package storysprout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Generates scene audio and joins the PCM samples into one WAV. */
final class GeminiNarrator {
    private static final String STYLE = "A young woman telling a story to someone sitting beside her. Warm, playful and natural, never like an announcer. Her speed keeps changing: fast and breathless during action, very slow and hushed during suspense, cheeky with a held-back laugh in funny moments, soft and gentle in tender ones. Uneven, human pauses. Expressive without overacting.";
    private static final int RATE = 24000;
    private static final int BYTES_PER_SECOND = RATE * 2;

    /** Joins scene audio with short pauses and returns caption cue times. */
    static String speak(String key, String text, String voice, boolean preview) throws IOException, AIServiceException {
        String[] scenes = text.split("\\f", -1);
        if (scenes.length > 3) throw new AIServiceException("Too many narration scenes.");
        String[] directions = preview ? new String[]{
            "Start very slowly and quietly. Pause between the short sentences. Build suspense.",
            "Hit BOOM with surprise, then speak fast and breathlessly through the chase.",
            "Pause before the punchline. Deliver the last sentence with a cheeky, held-back laugh."
        } : new String[]{
            "Open with relaxed curiosity. Soften and slow before a secret or reveal.",
            "Pick up the pace during action. Sound cheeky at a funny moment and slow down for suspense.",
            "Ease into the ending gently. Give the last line a little room to breathe."
        };
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        StringBuilder cues = new StringBuilder("[");
        for (int i = 0; i < scenes.length; i++) {
            if (scenes[i].isBlank()) throw new AIServiceException("Empty narration scene.");
            if (i > 0) {
                pcm.writeBytes(new byte[BYTES_PER_SECOND * (i == 1 ? 300 : 420) / 1000]);
                cues.append(',');
            }
            cues.append(pcm.size() / (double) BYTES_PER_SECOND);
            pcm.writeBytes(requestScene(key, scenes[i], voice, directions[i]));
        }
        ByteBuffer wave = ByteBuffer.allocate(44 + pcm.size()).order(ByteOrder.LITTLE_ENDIAN);
        wave.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcm.size());
        wave.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wave.putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(BYTES_PER_SECOND);
        wave.putShort((short) 2).putShort((short) 16);
        wave.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcm.size()).put(pcm.toByteArray());
        return "{\"mimeType\":\"audio/wav\",\"audioBase64\":"
                + Json.quote(Base64.getEncoder().encodeToString(wave.array())) + ",\"sceneStarts\":" + cues + "]}";
    }

    /** Sends only the transcript in text and the delivery direction in metadata. */
    private static byte[] requestScene(String key, String text, String voice, String direction)
            throws IOException, AIServiceException {
        String body = """
                {"model":"gemini-3.8-flash-tts","input":[{"type":"user_input","content":[
                {"type":"text","text":%s,"annotations":[{"type":"speech_metadata","style":%s}]}]}],
                "response_format":{"type":"audio","mime_type":"audio/l16","sample_rate":24000},
                "generation_config":{"speech_config":[{"voice":%s}]}}
                """.formatted(Json.quote(text), Json.quote(STYLE + " " + direction), Json.quote(voice));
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
            try (var out = connection.getOutputStream()) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            if (status != 200) throw new AIServiceException("Gemini narration returned HTTP " + status + ".");
            try (var in = connection.getInputStream()) {
                String reply = new String(in.readNBytes(8_000_001), StandardCharsets.UTF_8);
                int audio = reply.indexOf("\"output_audio\"");
                byte[] pcm = Base64.getDecoder().decode(Json.read(audio < 0 ? reply : reply.substring(audio), "data"));
                if (pcm.length == 0 || pcm.length % 2 != 0)
                    throw new AIServiceException("Gemini returned incomplete audio.");
                return pcm;
            }
        } finally {
            connection.disconnect();
        }
    }
}
