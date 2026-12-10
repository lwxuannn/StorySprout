# StorySprout

A local classroom web app for turning drawings into three-scene stories. The browser captures strokes and presents the story. Java validates the points, renders the sketch, calls the vision model, saves the result, and serves the web interface. The app uses text files for storage.

## Live Demo

[Open StorySprout Draw Studio](https://storysprout-u7hq.onrender.com/#studio)

For the full experience, use a laptop or desktop with a webcam.
Allow camera access to draw in the air, or choose **Try an example**
to explore a story. **Read Aloud** works best on a laptop or desktop.

The first visit may take about a minute if the server has been idle.

## Run locally

Install a JDK version 17 or later. On Windows, extract the project and double-click **Open StorySprout.cmd** to start the server on an available port and open your default browser. Keep its command window open while using the app. If the browser does not open, use the exact address printed in the command window. To run the course menu instead, open a terminal in the project folder and run:

```powershell
.\run.cmd
```

Open [StorySprout](http://127.0.0.1:8080) in a current desktop browser. Leave the terminal open while using the app. The default run also opens the course menu. Use `.\run.cmd --web` to run the browser app without the menu. Use `.\run.cmd --menu 8081` or `.\run.cmd --web 8081` to change the port. If Windows cannot find Java, set `JAVA_HOME` to your JDK installation directory.

On macOS or Linux, run from the project root:

```sh
javac --release 17 -encoding UTF-8 -d build src/storysprout/*.java
java -Dfile.encoding=UTF-8 -cp build storysprout.Main
```

In NetBeans, open the project folder as a Maven project, select JDK 17 or later, and use **Run File** on `src/storysprout/Main.java`. Set the working directory to the project root so Java can find `web/` and `config.txt`. Alternatively, use the IDE terminal to run the commands above. Maven is optional for the command-line build.

## Enable drawing recognition

Copy `config.example.txt` to `config.txt` in the project root. Replace `PASTE_KEY_HERE` with an evaluator-provided OpenAI API key that has access to `gpt-4.1-mini`, or set `OPENAI_MODEL` to a compatible vision model. Git ignores the real config, generated data, and build outputs. The app reads the file for each story request, so the key can be added during a run.

The provider receives the PNG sketch generated from points and the story-writing prompt. Camera frames and audio are never sent to Java or the provider. A missing key, connection failure, provider error, or unusable reply triggers `AIServiceException` and a clearly labeled built-in story. Offline mode uses a preset story and does not identify the drawing.

The integration uses [Chat Completions image input](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create) and [GPT-4.1 mini](https://developers.openai.com/api/docs/models/gpt-4.1-mini).

### Use ILMU API credits

If your course provides an ILMU API key with access to the image-capable `ilmu-glm-5.3` model, use these settings in `config.txt`:

```ini
AI_PROVIDER=ilmu
ILMU_API_KEY=PASTE_KEY_HERE
ILMU_MODEL=ilmu-glm-5.3
```

Replace the placeholder with your own ILMU API key. ILMUcode access in an editor and API access for StorySprout are separate capabilities. Check your course or [ILMU Console](https://console.ilmu.ai/) for API access. Java sends the rendered sketch to the selected provider. A console error with HTTP 401 indicates an authentication problem, and HTTP 429 can indicate a quota or rate limit.

### Use Google AI Studio

Create a Gemini API key in [Google AI Studio](https://aistudio.google.com/api-keys). Set the following in `config.txt`, and replace the placeholder locally:

```ini
AI_PROVIDER=gemini
GEMINI_API_KEY=PASTE_KEY_HERE
GEMINI_MODEL=gemini-3.1-flash-lite
GEMINI_FALLBACK_MODEL=gemini-3.5-flash-lite
```

StorySprout sends the sketch to the [Gemini compatibility endpoint](https://aistudio.google.com/docs/openai). When the primary model returns HTTP 503, the app makes one retry with the backup model. Without a backup setting, it retries the primary model. Both models use the same Google API key and project. Restart the Java server after installing this version so the updated backend compiles.

### Set the story language

Set `STORY_LANGUAGE=en` in `config.txt` for English, `STORY_LANGUAGE=ms` for Malay, or `STORY_LANGUAGE=zh-CN` for Mandarin Chinese. The app reads the setting for each AI story. The player requests a matching browser voice when available. Example and offline stories use English.

The model writes one continuous 8–10 sentence story for ages 5–7 using everyday words, short sentences, and a simple plot. It returns separate animation hints. Java divides the story at sentence boundaries to fit the three caption pages.

### Explore story words

Hover over, tap, or focus an underlined word in the captions to show its meaning. Select English, Malay, or Mandarin Chinese to see the word in that language. Definitions use the language of the story. The example and offline story include a built-in glossary. Older saved stories retain their original captions.

## Classroom demo

StorySprout opens on the papercraft homepage. Choose **Start air-drawing** to enter Draw Studio or **Try an example** to open the built-in story. Use the studio navigation to open **Story Shelf** for saved stories.

1. Open the studio and choose **Play an example** to see the three illustrated scenes, large captions, Next and Back controls, timed playback, and Read aloud.
2. Open the site in Chrome or Edge, choose **Use camera**, and allow camera access. Wait for hand tracking to start. In a well-lit room, hold one bare hand entirely in view.
3. Extend only your index finger and move it to draw. Lift a second finger or open your hand to move without drawing. The point-to-draw interaction was inspired by [AirDraw](https://github.com/Rugmini123/AirDraw/blob/main/gesture_utils.py). For keyboard drawing, focus the pad, use the arrow keys to move the pen, and press Enter to start or end a stroke.
4. Choose **Make my story**. With a valid key, the model returns an identified subject and a story about it. Without a key, display the fallback and continue to the **Story shelf**.
5. Choose **Read aloud** to narrate the current and following pages. The example and AI stories both request Leda from Gemini using gemini-3.8-flash-tts. Set GEMINI_API_KEY in the environment before launching StorySprout. The narration key is independent of the story generation settings in config.txt. Java joins scene clips into one WAV with short pauses and returns the scene timings so captions advance with the audio. When Gemini narration is unavailable, the player looks for a matching browser voice. The illustrated stage and loading graphic respect reduced motion.
6. In the console, choose **Storyteller** to make a story from a sample drawing, read by ID, or list stories. Choose **Educator** to list, read, delete with confirmation, and export a report. The educator menu is available to the local operator, and there are no user accounts. Restart and reopen the shelf to demonstrate persistence.

## Java course coverage

| Course topic | Where to demonstrate it |
| --- | --- |
| Java fundamentals, variables, expressions, input and output | `Main`, `ConsoleMenu`, `Drawing` |
| Selection and repetition | `ConsoleMenu.run`, `WebServer.handle`, `StoryStore.delete` |
| Plain arrays with separate counters | `Point[] points` and its `count` in `Drawing`; `StoredStory[] entries` and its `count` in `StoryStore` |
| Methods and parameters | Drawing validation, rendering, story creation, history lookup, and report export |
| File input and output | `AIHelper` reads config; `StoryStore` reloads history and writes history, logs, and reports |
| Classes and encapsulation | 18 top-level Java types, with drawing, playback data, storage, providers, HTTP, and menu responsibilities |
| Inheritance and polymorphism | Abstract `StoryCreator` with overridden `create` methods in `VisionStoryCreator` and `OfflineStoryCreator` |
| Exception handling | `AIServiceException` triggers offline generation. `InvalidDrawingException` returns a helpful HTTP 400 response. The menu handles invalid choices and IDs. |

The drawing limit is 6,000 points and the history limit is 1,000 stories. Use one running instance per project directory. The local HTTP listener binds to loopback. A remote classroom deployment would require a separate Java-capable host and a secure browser origin for camera access.

Hand tracking runs in the browser with the bundled Google MediaPipe Tasks Vision 0.10.21 and Hand Landmarker float16 model. The runtime and model load from the local Java server and do not require an internet connection. See [MediaPipe Hand Landmarker for Web](https://ai.google.dev/edge/mediapipe/solutions/vision/hand_landmarker/web_js) and the license in `web/hand/`.

Story Buddy uses the bundled eSpeak NG WebAssembly runtime, version 1.0.2 of the `espeak-ng` package. The license is included in `web/voice/LICENSE-eSpeak-NG.txt`. See the [versioned wrapper source and build instructions](https://github.com/ianmarmour/espeak-ng.js/tree/eec88dbcc1482b1a03a76cf9d2025a0acde8982e) and [eSpeak NG engine source](https://github.com/espeak-ng/espeak-ng).

## Text formats

All files use UTF-8. Java creates `data/` at startup and writes files as needed.

- `config.txt` has one `NAME=value` setting per line. The key is required for AI, and the model has a default.
- `data/stories.txt` has one tab-separated record per submitted drawing. It contains an integer ID, title, subject, mode, three groups of setting/symbol/caption, the point path, the story's language tag, and the glossary. Each glossary entry is stored on its own line as five tab-separated fields containing the word, definition, English, Malay, and simplified Chinese. Every outer field except the ID is UTF-8 Base64 so tabs, line breaks, and emoji round-trip safely. Java reloads it on startup and accepts older records without language or glossary columns.
- `data/next_id.txt` contains the next available numeric ID. IDs are reserved before generation, so a failed request can leave a gap.
- `data/ai_log.txt` is an append-only log. Each line contains a UTC timestamp, story ID, and JSON-quoted raw AI reply separated by tabs. Deleting a story removes it from the shelf. The AI log remains available for the evaluator.
- `data/story_report.txt` contains a timestamp, story count, and each saved story's title, subject, mode, and captions. Each export rewrites the report.
- The browser sends `x,y,start` records separated by newlines to `POST /api/stories`. Coordinates are integers from 0 to 511. A `start` value of 1 begins a stroke and 0 continues it. `GET /api/stories` returns saved stories. `GET /api/sample` returns the built-in example without saving it.

## Frontend and backend connection

For the report and demo video, show a drawing moving through the browser, Java, and back to the browser. Java serves the HTML, CSS, JavaScript, and local tracking assets. Browser JavaScript translates camera gestures into points and sends them to the Java HTTP server. Java validates those points, renders the sketch, generates the story through `AIHelper.ask(String)` or the offline creator, saves the result, and returns JSON. The browser presents the animation, captions, and vocabulary. It requests narration from `POST /api/speak`, with local speech as a fallback. The Scanner menu uses the same Java story service and store as the web app.

