"use strict";

const byId = id => document.getElementById(id);
const ink = byId("ink");
const pen = ink.getContext("2d");
const video = byId("video");
const player = byId("player");
const strokes = [];
const maxPoints = 6000;
let pointCount = 0;
let activeStroke = null;
const toolbar = byId("canvas-tools");
const toolButtons = Array.from(toolbar.querySelectorAll("button"));
const undoHistory = [];
const eraseRadius = 512 * 0.04;
let activeTool = toolbar.querySelector('[data-tool="red"]');
let erasing = false;
let dwell = null;
let peaceHeld = 0;
let peaceLatched = false;
let peaceReleaseFrames = 0;
let undoAllowedAt = 0;
let trackedAt = null;
let lostFrames = 0;
let trackedPalm = null;
let palmMisses = 0;
let releaseFrames = 0;
let keyboardInk = false;
let keyPosition = {x: 256, y: 256};
let stream = null;
let cameraPending = false;
let handTracker = null;
let cameraFrame = 0;
let lastFrameTime = -1;
let lastDetection = -Infinity;
let pointingFrames = 0;
let waitForRelease = false;
let smoothedPoint = null;
let busy = false;
let story;
let selectedWord = null;
let sceneIndex = 0;
let timer = 0;
let reading = false;
let speechToken = 0;
let narratorWorker = null;
let narratorAudio = null;
let narratorAudioUrl = null;
let narrationId = 0;
let preparedNarration = [];
let narrationRequest = null;

function drawingControls() {
  byId("placeholder").hidden = strokes.length > 0 || !!stream || document.activeElement === ink;
  for (const id of ["clear", "create"]) byId(id).disabled = !pointCount || busy;
}

function drawSegment(point, previous, colour) {
  pen.lineCap = "round";
  pen.lineJoin = "round";
  pen.lineWidth = 6;
  pen.fillStyle = pen.strokeStyle = colour;
  pen.beginPath();
  if (previous) {
    pen.moveTo(previous.x, previous.y);
    pen.lineTo(point.x, point.y);
    pen.stroke();
  } else {
    pen.arc(point.x, point.y, 3, 0, Math.PI * 2);
    pen.fill();
  }
}

function addPoint(point) {
  if (busy) return;
  if (toolbarHit(point).inside) { stopStroke(); return; }
  if (activeTool.dataset.tool === "eraser") {
    eraseAt(point);
    return;
  }
  if (pointCount >= maxPoints) {
    byId("status").textContent = "Your drawing is full. Make a story, undo a line, or start over.";
    return;
  }
  if (!activeStroke) {
    rememberDrawing();
    activeStroke = {colour: activeTool.dataset.colour, points: []};
    strokes.push(activeStroke);
  }
  const previous = activeStroke.points.at(-1);
  if (previous && previous.x === point.x && previous.y === point.y) return;
  activeStroke.points.push(point);
  pointCount++;
  drawSegment(point, previous, activeStroke.colour);
  if (activeStroke.points.length === 1) drawingControls();
}

function redraw() {
  pen.clearRect(0, 0, ink.width, ink.height);
  for (const {points, colour} of strokes) points.forEach((point, i) => drawSegment(point, points[i - 1], colour));
  drawingControls();
}

function stopStroke() {
  activeStroke = null;
  erasing = false;
}

// Save one snapshot per drawn stroke or continuous erase gesture.
function rememberDrawing() {
  undoHistory.push(strokes.slice());
  if (undoHistory.length > 30) undoHistory.shift();
}

function touchesStroke(point, stroke) {
  return stroke.points.some((end, i) => {
    const start = stroke.points[i - 1] || end;
    const dx = end.x - start.x, dy = end.y - start.y;
    const lengthSquared = dx * dx + dy * dy;
    const fraction = lengthSquared ? Math.max(0, Math.min(1,
      ((point.x - start.x) * dx + (point.y - start.y) * dy) / lengthSquared)) : 0;
    return Math.hypot(point.x - start.x - dx * fraction, point.y - start.y - dy * fraction) <= eraseRadius;
  });
}

function eraseAt(point) {
  const remaining = strokes.filter(stroke => !touchesStroke(point, stroke));
  if (remaining.length === strokes.length) return;
  if (!erasing) rememberDrawing();
  erasing = true;
  strokes.splice(0, strokes.length, ...remaining);
  pointCount = strokes.reduce((count, stroke) => count + stroke.points.length, 0);
  redraw();
}

function undoAction() {
  if (busy) return;
  if (pointingFrames) waitForRelease = true;
  stopStroke();
  keyboardInk = false;
  const snapshot = undoHistory.pop();
  if (!snapshot) {
    byId("status").textContent = "Nothing to undo yet.";
    return;
  }
  strokes.splice(0, strokes.length, ...snapshot);
  pointCount = strokes.reduce((count, stroke) => count + stroke.points.length, 0);
  redraw();
  byId("status").textContent = "Undone.";
}

function selectCanvasTool(button) {
  if (busy) return;
  if (button.dataset.tool === "undo") { undoAction(); return; }
  if (activeTool !== button) stopStroke();
  activeTool = button;
  for (const tool of toolButtons) {
    if (tool.dataset.tool !== "undo") tool.setAttribute("aria-pressed", String(tool === button));
  }
  const eraser = button.dataset.tool === "eraser";
  const dot = byId("pen-dot");
  dot.style.setProperty("--pen-colour", button.dataset.colour || "transparent");
  dot.classList.toggle("eraser-cursor", eraser);
  byId("status").textContent = eraser ? "Eraser on." : "Pen colour: " + button.dataset.tool + ".";
}

for (const button of toolButtons) button.addEventListener("click", () => selectCanvasTool(button));

// Map webcam coordinates to the on-canvas buttons, including responsive layout changes.
function toolbarHit(point) {
  const canvas = ink.getBoundingClientRect();
  const x = canvas.left + point.x / 512 * canvas.width;
  const y = canvas.top + point.y / 512 * canvas.height;
  const contains = rect => x >= rect.left && x < rect.right && y >= rect.top && y < rect.bottom;
  const inside = contains(toolbar.getBoundingClientRect());
  return {inside, button: inside ? toolButtons.find(tool => contains(tool.getBoundingClientRect())) : null};
}

function resetDwell() {
  if (dwell) {
    dwell.button.classList.remove("dwelling");
    dwell.button.style.removeProperty("--dwell");
  }
  dwell = null;
}

function updateDwell(button, elapsed) {
  if (dwell?.button !== button) {
    resetDwell();
    if (!button) return;
    dwell = {button, elapsed: 0, fired: false};
    button.classList.add("dwelling");
    button.style.setProperty("--dwell", "0turn");
    return;
  }
  if (!dwell || dwell.fired) return;
  dwell.elapsed += elapsed;
  button.style.setProperty("--dwell", Math.min(1, dwell.elapsed / 800) + "turn");
  if (dwell.elapsed >= 800) {
    dwell.fired = true;
    selectCanvasTool(button);
  }
}

function updatePeaceUndo(peace, elapsed, now) {
  if (!peace) {
    if (++peaceReleaseFrames >= 3) {
      peaceHeld = 0;
      peaceLatched = false;
    }
    return;
  }
  if (peaceReleaseFrames) elapsed = 0;
  peaceReleaseFrames = 0;
  peaceHeld += elapsed;
  if (peaceHeld >= 1000 && !peaceLatched && now >= undoAllowedAt) {
    peaceLatched = true;
    undoAllowedAt = now + 1500;
    undoAction();
  }
}

function showPen(point) {
  const dot = byId("pen-dot");
  dot.style.setProperty("--x", point.x / 5.12 + "%");
  dot.style.setProperty("--y", point.y / 5.12 + "%");
  dot.hidden = false;
}

ink.addEventListener("focus", drawingControls);
ink.addEventListener("blur", () => {
  if (keyboardInk) stopStroke();
  keyboardInk = false;
  if (!stream) byId("pen-dot").hidden = true;
  drawingControls();
});
ink.addEventListener("keydown", event => {
  const directions = {ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1]};
  if (!(event.key in directions) && event.key !== "Enter") return;
  event.preventDefault();
  if (busy) return;
  if (pointingFrames && !waitForRelease) {
    waitForRelease = true;
    stopStroke();
  }
  if (event.key === "Enter") {
    if (event.repeat) return;
    keyboardInk = !keyboardInk;
    stopStroke();
    if (keyboardInk) addPoint(keyPosition);
  } else {
    const [dx, dy] = directions[event.key];
    keyPosition = {
      x: Math.max(0, Math.min(511, keyPosition.x + dx * 8)),
      y: Math.max(0, Math.min(511, keyPosition.y + dy * 8))
    };
    if (keyboardInk) addPoint(keyPosition);
  }
  showPen(keyPosition);
});

function editDrawing() {
  if (pointingFrames) waitForRelease = true;
  keyboardInk = false;
  stopStroke();
  strokes.length = 0;
  pointCount = 0;
  undoHistory.length = 0;
  byId("status").textContent = "";
  redraw();
}
byId("clear").onclick = editDrawing;

function stopCamera() {
  if (stream) for (const track of stream.getTracks()) track.stop();
  stream = null; cancelAnimationFrame(cameraFrame);
  if (handTracker) handTracker.close();
  handTracker = null;
  lastFrameTime = -1; lastDetection = -Infinity; smoothedPoint = null;
  pointingFrames = 0; waitForRelease = false;
  resetDwell();
  lostFrames = releaseFrames = peaceHeld = peaceReleaseFrames = 0;
  peaceLatched = false;
  trackedAt = null;
  trackedPalm = null;
  palmMisses = 0;
  if (!keyboardInk) stopStroke();
  video.srcObject = null;
  video.hidden = byId("pen-dot").hidden = byId("camera-tools").hidden = true;
  byId("camera").textContent = "Use camera";
  byId("mode-hint").textContent = "Point with one finger to draw.";
  drawingControls();
}

byId("camera").onclick = async () => {
  if (stream) { stopCamera(); byId("status").textContent = ""; return; }
  cameraPending = true; byId("camera").disabled = true;
  byId("status").textContent = "Waiting for camera permission...";
  try {
    const camera = await navigator.mediaDevices.getUserMedia({video:{width:640,height:480},audio:false});
    if (!cameraPending) { for (const t of camera.getTracks()) t.stop(); return; }
    stream = camera;
    for (const t of camera.getTracks()) t.onended = stopCamera;
    video.srcObject = camera; await video.play();
    if (!cameraPending || stream !== camera) return;
    video.hidden = false; drawingControls();
    byId("status").textContent = "Starting hand tracking...";
    const {FilesetResolver, HandLandmarker} = await import("/hand/vision_bundle.mjs");
    const files = await FilesetResolver.forVisionTasks("/hand/wasm");
    const tracker = await HandLandmarker.createFromOptions(files, {
      baseOptions: {modelAssetPath:"/hand/hand_landmarker.task",delegate:"CPU"},
      runningMode:"VIDEO", numHands:2,
      minHandDetectionConfidence: 0.38,
      minHandPresenceConfidence: 0.38,
      minTrackingConfidence: 0.4
    });
    if (!cameraPending || stream !== camera) { tracker.close(); return; }
    handTracker = tracker;
    byId("camera-tools").hidden = false;
    byId("camera").textContent = "Turn camera off";
    byId("mode-hint").textContent = "Point with one finger to draw.";
    byId("status").textContent = "Hold one hand up so your whole hand is in view.";
    cameraFrame = requestAnimationFrame(followHand);
  } catch (error) {
    const cancelled = !cameraPending, hadCamera = !!stream;
    stopCamera();
    if (!cancelled) { console.error(error); byId("status").textContent = "Camera unavailable. Allow access and close other apps using it."; }
  } finally { cameraPending = false; byId("camera").disabled = false; }
};

function followHand(now) {
  if (!stream || !handTracker) return;
  try {
    if (video.readyState >= 2 && video.currentTime !== lastFrameTime && now - lastDetection >= 28) {
      lastFrameTime = video.currentTime; lastDetection = now;
      const result = handTracker.detectForVideo(video, now);
      const selected = selectDrawingHand(result);
      handleHand(selected?.hand, selected?.worldHand, now);
    }
  } catch(e) { console.error(e); stopCamera(); byId("status").textContent = "Hand tracking stopped."; return; }
  cameraFrame = requestAnimationFrame(followHand);
}

// Prefer the closest hand at first, then follow its palm across frames.
function selectDrawingHand(result) {
  const aspect = video.videoWidth / video.videoHeight || 1;
  const candidates = result.landmarks.map((hand, index) => {
    const wrist = hand[0], knuckle = hand[9];
    return {
      hand, worldHand: result.worldLandmarks?.[index],
      side: result.handedness?.[index]?.[0]?.categoryName,
      x: (wrist.x + knuckle.x) * aspect / 2,
      y: (wrist.y + knuckle.y) / 2,
      size: Math.hypot((wrist.x - knuckle.x) * aspect, wrist.y - knuckle.y)
    };
  });
  let selected;
  if (trackedPalm) {
    let bestScore = Infinity;
    for (const candidate of candidates) {
      const travel = Math.hypot(candidate.x - trackedPalm.x, candidate.y - trackedPalm.y);
      const scale = candidate.size / trackedPalm.size;
      if (scale < 0.62 || scale > 1.65 ||
          travel > Math.max(0.10, trackedPalm.size * 1.25) + Math.min(palmMisses, 4) * 0.012) continue;
      const sidePenalty = candidate.side && trackedPalm.side && candidate.side !== trackedPalm.side ? 0.07 : 0;
      const score = travel + Math.abs(Math.log(scale)) * 0.18 + sidePenalty;
      if (score < bestScore) { selected = candidate; bestScore = score; }
    }
    if (!selected) {
      // Keep looking for the same hand through a brief occlusion.
      if (++palmMisses >= 15) trackedPalm = null;
      return;
    }
  } else {
    for (const candidate of candidates) {
      if (candidate.size > (selected?.size ?? 0)) selected = candidate;
    }
  }
  if (selected) {
    trackedPalm = {x: selected.x, y: selected.y, size: selected.size, side: selected.side};
    palmMisses = 0;
  }
  return selected;
}

function fingerExtended(hand, base, aspect, threshold = 0.84) {
  const dist = (a,b) => Math.hypot((a.x-b.x)*aspect, a.y-b.y, ((a.z??0)-(b.z??0))*aspect);
  const [j,m,l,t] = hand.slice(base,base+4);
  const len = dist(j,m)+dist(m,l)+dist(l,t);
  return len > 0 && dist(j,t) >= len * threshold && dist(hand[0],t) > dist(hand[0],m);
}

// Keep small movements steady while letting quicker strokes catch up to the finger.
function smoothFingertip(previous, raw) {
  if (!previous) return raw;
  const travel = Math.hypot(raw.x - previous.x, raw.y - previous.y);
  const response = Math.min(0.94, 0.52 + travel * 0.04);
  return {
    x: previous.x + (raw.x - previous.x) * response,
    y: previous.y + (raw.y - previous.y) * response
  };
}

function handleHand(hand, worldHand, now = performance.now()) {
  if (keyboardInk) return;
  const dot = byId("pen-dot");
  if (!hand) {
    // Short tracking gaps pause timers and ink without changing the selected tool or pose.
    trackedAt = null;
    if (++lostFrames < 5) return;
    if (lostFrames === 5) byId("mode-hint").textContent = "Hold your hand where the camera can see it.";
    resetDwell();
    peaceHeld = peaceReleaseFrames = 0;
    peaceLatched = false;
    dot.hidden = true;
    dot.classList.remove("inking");
    smoothedPoint = null;
    pointingFrames = releaseFrames = 0;
    stopStroke();
    return;
  }
  if (lostFrames >= 5) byId("mode-hint").textContent = "Point to draw. Open your hand to stop.";
  lostFrames = 0;
  const elapsed = trackedAt === null ? 0 : Math.min(65, now - trackedAt);
  trackedAt = now;
  const index = hand[8], pose = worldHand || hand;
  const aspect = worldHand ? 1 : video.videoWidth / video.videoHeight || 1;
  // A slightly bent index finger can start ink; a small bend won't end a stroke.
  const indexUp = fingerExtended(pose, 5, aspect, pointingFrames === 2 ? 0.73 : 0.79);
  const [middle, ring, pinky] = [9, 13, 17].map(base => fingerExtended(pose, base, aspect));
  const pointing = indexUp && !middle && !ring && !pinky;
  const peace = indexUp && middle && !ring && !pinky;
  const bound = v => Math.max(0, Math.min(511, v));
  const raw = {x: bound((1 - index.x) * 511), y: bound(index.y * 511)};
  smoothedPoint = smoothFingertip(smoothedPoint, raw);
  const point = {x: Math.round(smoothedPoint.x), y: Math.round(smoothedPoint.y)};
  showPen(point);
  const hit = toolbarHit(raw);
  if (hit.inside || toolbarHit(point).inside) {
    stopStroke();
    pointingFrames = releaseFrames = 0;
    dot.classList.remove("inking");
    updatePeaceUndo(false, 0, now);
    updateDwell(hit.button, elapsed);
    return;
  }
  resetDwell();
  updatePeaceUndo(peace, elapsed, now);
  if (pointing) {
    releaseFrames = 0;
    pointingFrames = Math.min(pointingFrames + 1, 2);
  } else if (++releaseFrames >= 2 || peace) {
    pointingFrames = 0;
    waitForRelease = false;
    stopStroke();
  }
  const drawing = pointing && pointingFrames === 2 && !waitForRelease;
  dot.classList.toggle("inking", drawing);
  if (drawing) addPoint(point);
}

// ── Submit drawing to server ───────────────────────
async function api(url, options) {
  const r = await fetch(url, options);
  const p = await r.json();
  if (!r.ok) throw new Error(p.error || "Please try again.");
  return p;
}

byId("create").onclick = async () => {
  if (!pointCount || busy) return;
  busy = true; cameraPending = false; stopCamera(); drawingControls();
  byId("status").textContent = "";
  byId("story-loading").hidden = false;
  byId("sample").disabled = true;
  byId("camera").disabled = true;
  warmNarrator();
  const scale = Math.min(1, ink.clientHeight / ink.clientWidth);
  const body = strokes.flatMap(stroke => stroke.points.map(({x, y}, i) =>
    [x, Math.round(256 + (y - 256) * scale), i === 0 ? 1 : 0].join(","))).join("\n");
  try {
    const result = await api("/api/stories", {
      method:"POST", headers:{"Content-Type":"text/plain"}, body
    });
    byId("status").textContent = result.notice || "";
    if (view === "studio") openStory(result.story, result.notice);
    if (!byId("shelf").hidden) loadShelf();
  } catch(e) {
    byId("status").textContent = e.message || "The story could not be made. Please try again.";
  } finally {
    byId("story-loading").hidden = true;
    byId("sample").disabled = false;
    byId("camera").disabled = false;
    busy = false;
    drawingControls();
  }
};

const views = ["home", "studio", "shelf", "gallery"];

function currentView() {
  const name = location.hash.slice(1);
  return views.includes(name) ? name : "home";
}

let view = null;
function switchView() {
  const next = currentView();
  if (view === next) return;
  if (view === "studio") { cameraPending = false; stopCamera(); }
  if (player.open) player.close();
  const hadView = view !== null;
  view = next;
  byId("main-tabs").hidden = next === "home";
  for (const name of views) byId(name).hidden = name !== next;
  for (const name of views) {
    const tab = byId(name + "-tab");
    if (!tab) continue;
    if (name === next) tab.setAttribute("aria-current", "page");
    else tab.removeAttribute("aria-current");
  }
  if (hadView) byId(next + "-title").focus();
  if (next === "shelf") loadShelf();
}

async function showExample(statusId) {
  const startingView = view;
  if (busy) return;
  warmNarrator();
  try {
    const example = await api("/api/sample");
    if (view === startingView && !busy) openStory(example);
  } catch {
    byId(statusId).textContent = "The example is unavailable. Try again.";
  }
}

byId("sample").onclick = () => showExample("status");
byId("home-example").onclick = () => showExample("home-status");
byId("gallery-example").onclick = () => showExample("gallery-status");
window.addEventListener("hashchange", switchView);
switchView();

async function loadShelf() {
  const list = byId("saved"), status = byId("shelf-status");
  status.textContent = "Loading your stories..."; list.replaceChildren();
  try {
    const stories = await api("/api/stories");
    status.textContent = stories.length ? "" : "Your shelf is empty. Make a story in the studio.";
    stories.forEach(savedStory => {
      const card = document.createElement("article"); card.className = "card";
      const title = document.createElement("h2"); title.textContent = savedStory.title;
      const subj = document.createElement("p"); subj.textContent = savedStory.subject;
      const btn = document.createElement("button"); btn.className="button secondary";
      btn.textContent = "Play story"; btn.setAttribute("aria-label","Play "+savedStory.title);
      btn.onclick = () => openStory(savedStory);
      card.append(title,subj,btn); list.appendChild(card);
    });
  } catch(_) { status.textContent = "Could not load your stories."; }
}

// ── Story player ────────────────────────────────────
function openStory(selected, notice="") {
  cameraPending=false; stopCamera(); stopPlayback();
  story = selected; sceneIndex = 0;
  preparedNarration = [];
  byId("story-title").lang = story.language||"en";
  byId("story-title").textContent = story.title;
  byId("story-subject").textContent = "Inspired by: " + story.subject;
  const noteEl = byId("story-notice");
  noteEl.textContent = notice || (story.mode==="offline"?"This story was made in offline mode.":"");
  noteEl.hidden = !noteEl.textContent;
  byId("audio-status").textContent = "";
  renderScene();
  if (!player.open) player.showModal();
  byId("speak").focus();
}

function renderScene() {
  const sc = story.scenes[sceneIndex];
  const setting = ["meadow","ocean","night"].includes(sc.setting)?sc.setting:"meadow";
  const stage = byId("stage");
  stage.className = "stage "+setting;
  const actor = byId("symbol");
  actor.classList.remove("actor"); void actor.offsetWidth;
  actor.textContent = sc.symbol; actor.classList.add("actor");
  renderCaption(sc.caption);
  byId("progress").textContent = "Scene "+(sceneIndex+1)+" of "+story.scenes.length;
  byId("previous").disabled = sceneIndex===0;
  const next = byId("next");
  next.textContent = sceneIndex === story.scenes.length - 1 ? "Quit" : "Next";
  const current = prepareNarration(sceneIndex);
  const pages = preparedNarration;
  const following = sceneIndex + 1;
  current?.promise.then(() => {
    if (pages === preparedNarration) prepareNarration(following);
  }).catch(() => {});
}
function renderCaption(text) {
  const caption = byId("caption");
  caption.lang = story.language||"en";
  caption.replaceChildren(); selectedWord = null;
  byId("word-details").hidden = true; byId("word-hint").hidden = false;
  byId("word-announcement").textContent = ""; byId("vocabulary").hidden = true;
  const words = new Map((story.vocabulary||[]).map(e=>[e.word.toLowerCase(), e]));
  if (!words.size) { caption.textContent = text; return; }
  const escapeRe = w => Array.from(w,c=>"\\^$.*+?()[]{}|".includes(c)?"\\"+c:c).join("");
  const patterns = [...words.keys()].sort((a,b)=>b.length-a.length)
    .map(w => { const s=/^[\p{Script=Latin}\p{N}]/u.test(w)?"(?<![\\p{L}\\p{N}])":""; const e=/[\p{Script=Latin}\p{N}]$/u.test(w)?"(?![\\p{L}\\p{N}])":""; return s+escapeRe(w)+e; });
  let offset = 0;
  for (const match of text.matchAll(new RegExp(patterns.join("|"),"giu"))) {
    const entry = words.get(match[0].toLowerCase()); if (!entry) continue;
    caption.append(document.createTextNode(text.slice(offset,match.index)));
    const btn = document.createElement("button"); btn.type="button"; btn.className="word-button";
    btn.textContent = match[0]; btn.setAttribute("aria-controls","word-details");
    const reveal = () => showWord(entry);
    btn.addEventListener("pointerenter",reveal); btn.addEventListener("focus",reveal);
    btn.addEventListener("click",reveal); caption.append(btn);
    offset = match.index+match[0].length; byId("vocabulary").hidden = false;
  }
  caption.append(document.createTextNode(text.slice(offset)));
}

function showWord(entry) {
  if (selectedWord===entry) return;
  selectedWord = entry;
  const lang = story.language||"en";
  byId("selected-word").lang = byId("word-definition").lang = lang;
  byId("selected-word").textContent = entry.word+" *";
  byId("word-definition").textContent = entry.definition;
  byId("word-details").hidden = false; byId("word-hint").hidden = true;
  showTranslation();
}

function showTranslation() {
  if (!selectedWord) return;
  const sel = byId("word-language"), trans = byId("word-translation");
  trans.lang = sel.value; trans.textContent = selectedWord.translations[sel.value]||"";
  const ann = byId("word-announcement");
  ann.replaceChildren(
    byId("word-definition").cloneNode(true),
    document.createTextNode(" "+sel.selectedOptions[0].textContent+": "),
    trans.cloneNode(true));
  for (const n of ann.children) n.removeAttribute("id");
}
byId("word-language").addEventListener("change", showTranslation);

function updatePlaybackButtons() {
  byId("speak").textContent = reading ? "Stop reading" : "Read aloud";
}

function stopPlayback() {
  clearTimeout(timer); reading = false; speechToken++;
  narrationRequest?.abort();
  narrationRequest = null;
  byId("audio-status").textContent = "";
  releaseNarratorAudio();
  updatePlaybackButtons();
}

function advance() {
  if (sceneIndex===story.scenes.length-1) { stopPlayback(); return; }
  sceneIndex++; renderScene(); runScene();
}

function releaseNarratorAudio() {
  if (narratorAudio) { narratorAudio.onended=narratorAudio.onerror=null; narratorAudio.pause(); narratorAudio=null; }
  if (narratorAudioUrl) URL.revokeObjectURL(narratorAudioUrl); narratorAudioUrl=null;
}

function getNarratorWorker() {
  if (!narratorWorker) narratorWorker = new Worker("/voice/story-buddy.js", {type: "module"});
  return narratorWorker;
}

function warmNarrator() {
  try {
    getNarratorWorker().postMessage({warm: true});
  } catch {
    // Read aloud can retry if warming the worker fails.
  }
}

function renderKidAudio(text, language, id) {
  const worker = getNarratorWorker();
  return new Promise((resolve,reject) => {
    const disconnect = () => { worker.removeEventListener("message",receive); worker.removeEventListener("error",fail); };
    const fail = () => { disconnect(); worker.terminate(); if(narratorWorker===worker)narratorWorker=null; reject(new Error("Kid narrator could not start")); };
    const receive = ({data}) => { if(data.id!==id)return; disconnect(); if(data.failed)reject(new Error("Kid narration failed")); else resolve(data.wave); };
    worker.addEventListener("message",receive); worker.addEventListener("error",fail);
    worker.postMessage({text,language,id});
  });
}

function narrationIsCurrent(token) {
  return token === speechToken && reading;
}

function playNarration(wave, token, onFailure) {
  if (!narrationIsCurrent(token)) return;
  narratorAudioUrl = URL.createObjectURL(new Blob([wave], {type: "audio/wav"}));
  const audio = new Audio(narratorAudioUrl);
  narratorAudio = audio;
  const fail = () => {
    if (!narrationIsCurrent(token) || narratorAudio !== audio) return;
    releaseNarratorAudio();
    onFailure();
  };
  audio.onended = () => {
    if (!narrationIsCurrent(token) || narratorAudio !== audio) return;
    releaseNarratorAudio();
    timer = setTimeout(advance, 350);
  };
  audio.onerror = fail;
  audio.play().then(() => {
    if (narrationIsCurrent(token) && narratorAudio === audio) byId("audio-status").textContent = "";
  }).catch(fail);
}

async function readWithStoryBuddy(token) {
  if (!narrationIsCurrent(token)) return;
  const fail = () => {
    if (!narrationIsCurrent(token)) return;
    stopPlayback();
    byId("audio-status").textContent = "The kid narrator could not play. Try Read aloud again.";
  };
  try {
    const prepared = prepareNarration(sceneIndex);
    if (!prepared.wave) byId("audio-status").textContent = "Getting the narrator ready…";
    playNarration(prepared.wave || await prepared.promise, token, fail);
  } catch {
    fail();
  }
}

// Prepare the same local fallback ahead of time for every story.
function prepareNarration(index) {
  if (!story.scenes[index]) return null;
  const pages = preparedNarration;
  if (pages[index]) return pages[index];
  const entry = {wave: null};
  const text = story.scenes[index].caption;
  const language = story.language || "en";
  entry.promise = Promise.resolve().then(() => renderKidAudio(text, language, ++narrationId))
    .then(wave => { entry.wave = wave; return wave; })
    .catch(error => {
      if (pages[index] === entry) delete pages[index];
      throw error;
    });
  entry.promise.catch(() => {});
  pages[index] = entry;
  return entry;
}

/** Use the same online voice for examples, saved stories, and generated stories. */
async function speakTrilingualText(text, language, token) {
  const request = new AbortController();
  narrationRequest = request;
  const timeout = setTimeout(() => request.abort(), 16000);
  byId("audio-status").textContent = "Getting the narrator ready…";
  const fallback = () => readWithStoryBuddy(token);
  try {
    const response = await fetch("/api/speak", {
      method: "POST",
      headers: {"Content-Type": "application/json"},
      body: JSON.stringify({text, language}),
      signal: request.signal
    });
    if (!response.ok) throw new Error("Online narrator unavailable");
    const result = await response.json();
    if (result.mimeType !== "audio/wav" || typeof result.audioBase64 !== "string"
        || !result.audioBase64.startsWith("UklGR")) throw new Error("Invalid audio");
    if (narrationIsCurrent(token)) {
      const wave = Uint8Array.from(atob(result.audioBase64), char => char.charCodeAt(0));
      playNarration(wave, token, fallback);
    }
  } catch {
    if (narrationIsCurrent(token)) fallback();
  } finally {
    clearTimeout(timeout);
    if (narrationRequest === request) narrationRequest = null;
  }
}

function runScene() {
  speakTrilingualText(story.scenes[sceneIndex].caption, story.language || "en", ++speechToken);
}

function startPlayback() {
  if (reading) { stopPlayback(); return; }
  reading = true;
  updatePlaybackButtons();
  runScene();
}

byId("speak").onclick = startPlayback;
byId("previous").onclick = () => { stopPlayback(); sceneIndex--; renderScene(); };
byId("next").onclick = () => {
  if (sceneIndex === story.scenes.length - 1) {
    player.close();
    return;
  }
  stopPlayback();
  sceneIndex++;
  renderScene();
};
byId("close").onclick = () => player.close();
player.addEventListener("close", stopPlayback);
window.addEventListener("pagehide", () => { stopCamera(); stopPlayback(); });
