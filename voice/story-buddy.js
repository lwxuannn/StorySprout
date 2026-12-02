import createSynthesizer from "./espeak-ng.js";

const profile = [
  "language variant",
  "name Story Buddy",
  "gender female 8",
  "pitch 180 245",
  "formant 0 115 95 130",
  "formant 1 119 110 110",
  "formant 2 121 110 108",
  "formant 3 121 105 105",
  "formant 4 118 105 105",
  "formant 5 115 105 105"
].join("\n") + "\n";

let engineBytes;
let loadingEngine;
let queue = Promise.resolve();

async function loadEngine() {
  if (engineBytes) return engineBytes;
  if (!loadingEngine) {
    loadingEngine = fetch(new URL("./espeak-ng.wasm", import.meta.url)).then(async response => {
      if (!response.ok) throw new Error("Speech engine could not load");
      engineBytes = new Uint8Array(await response.arrayBuffer());
      return engineBytes;
    }).finally(() => { loadingEngine = null; });
  }
  return loadingEngine;
}

async function narrate({text, language}) {
  const bytes = await loadEngine();
  const base = language.toLowerCase().split("-")[0];
  const voice = base === "zh" ? "cmn" : base === "en" ? "en-us" : base;
  const engine = await createSynthesizer({
    wasmBinary: bytes,
    arguments: ["-v", voice + "+storybuddy", "-s", "150", "-w", "/speech.wav", "-f", "/story.txt"],
    onRuntimeInitialized() {
      this.FS.writeFile("/usr/local/share/espeak-ng-data/voices/!v/storybuddy", profile);
      this.FS.writeFile("/story.txt", text);
    }
  });
  return engine.FS.readFile("/speech.wav").buffer;
}

self.onmessage = ({data}) => {
  if (data.warm) { loadEngine().catch(() => {}); return; }
  queue = queue.then(async () => {
    try {
      const wave = await narrate(data);
      self.postMessage({id: data.id, wave}, [wave]);
    } catch {
      self.postMessage({id: data.id, failed: true});
    }
  });
};
