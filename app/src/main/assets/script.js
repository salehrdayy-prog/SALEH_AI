"use strict";

const statusTitle = document.getElementById("statusTitle");
const statusText = document.getElementById("statusText");
const statusPill = document.getElementById("statusPill");
const listenerPill = document.getElementById("listenerPill");
const message = document.getElementById("message");
const listenerButton = document.getElementById("listenerButton");
const stopListenerButton = document.getElementById("stopListenerButton");
const voiceButton = document.getElementById("voiceButton");
const wakeButton = document.getElementById("wakeButton");
const sleepButton = document.getElementById("sleepButton");
const serverUrlInput = document.getElementById("serverUrl");
const saveServerButton = document.getElementById("saveServerButton");
const pairingCodeInput = document.getElementById("pairingCode");
const connectButton = document.getElementById("connectButton");
const chatConnection = document.getElementById("chatConnection");
const chatMessages = document.getElementById("chatMessages");
const chatForm = document.getElementById("chatForm");
const chatInput = document.getElementById("chatInput");
const sendButton = document.getElementById("sendButton");
const stopSpeechButton = document.getElementById("stopSpeechButton");

let assistantAwake = false;
let listenerActive = localStorage.getItem("listenerActive") === "true";
let biometricRequestInProgress = false;
let voiceRequestInProgress = false;
let chatRequestInProgress = false;
let apiBaseUrl = "";
let appToken = sessionStorage.getItem("salehAiAppToken") || "";
const conversation = [];

function renderState() {
  if (assistantAwake) {
    statusTitle.textContent = "دستیار فعال است";
    statusText.textContent = "احراز هویت انجام شده است. اکنون می‌توانی سؤال متنی یا صوتی بپرسی.";
    statusPill.textContent = "● فعال";
    statusPill.className = "status-pill awake";
    wakeButton.disabled = true;
    sleepButton.disabled = false;
  } else {
    statusTitle.textContent = "دستیار خواب است";
    statusText.textContent = "برای فعال‌سازی، فرمان بیدارباش را بگو یا دکمه را بزن.";
    statusPill.textContent = "● خواب";
    statusPill.className = "status-pill asleep";
    wakeButton.disabled = false;
    sleepButton.disabled = true;
  }

  listenerPill.textContent = listenerActive ? "● شنود دائمی فعال" : "شنود دائمی خاموش";
  listenerPill.className = listenerActive ? "listener-pill on" : "listener-pill off";
  listenerButton.disabled = listenerActive;
  stopListenerButton.disabled = !listenerActive;
  chatInput.disabled = !assistantAwake || chatRequestInProgress;
  sendButton.disabled = !assistantAwake || chatRequestInProgress;
  voiceButton.disabled = voiceRequestInProgress || biometricRequestInProgress || chatRequestInProgress;
}

function setVoiceBusy(busy) {
  voiceRequestInProgress = busy;
  renderState();
}

function setChatConnection(ready, text) {
  chatConnection.textContent = text;
  chatConnection.className = ready ? "connection-badge on" : "connection-badge off";
}

function normalizeServerUrl(value) {
  const trimmed = String(value || "").trim().replace(/\/+$/, "");
  if (!trimmed) return "";
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== "https:" || parsed.username || parsed.password ||
        parsed.pathname !== "/" || parsed.search || parsed.hash) {
      return null;
    }
    return parsed.origin;
  } catch {
    return null;
  }
}

function saveServerUrl() {
  const normalized = normalizeServerUrl(serverUrlInput.value);
  if (normalized === null) {
    message.textContent = "نشانی سرور معتبر نیست؛ یک نشانی کامل HTTPS وارد کن.";
    setChatConnection(false, "نشانی نامعتبر");
    return;
  }
  if (!normalized) {
    apiBaseUrl = "";
    localStorage.removeItem("salehAiServerUrl");
    setChatConnection(false, "سرور تنظیم نشده");
    message.textContent = "نشانی سرور پاک شد.";
    return;
  }
  if (apiBaseUrl !== normalized) {
    appToken = "";
    sessionStorage.removeItem("salehAiAppToken");
    setChatConnection(false, "نیازمند اتصال امن");
  }
  apiBaseUrl = normalized;
  localStorage.setItem("salehAiServerUrl", apiBaseUrl);
  message.textContent = "نشانی سرور ذخیره شد. اکنون کد اتصال خصوصی را وارد کن.";
}

async function connectToServer() {
  if (!apiBaseUrl) {
    message.textContent = "ابتدا نشانی سرور را ذخیره کن.";
    return;
  }
  const code = pairingCodeInput.value.trim();
  if (!code) {
    message.textContent = "کد اتصال خصوصی را وارد کن.";
    pairingCodeInput.focus();
    return;
  }
  connectButton.disabled = true;
  message.textContent = "در حال برقراری اتصال امن...";
  try {
    const response = await fetch(apiBaseUrl + "/api/pair", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code })
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok || typeof data.token !== "string") {
      throw new Error(data.error || "اتصال امن برقرار نشد.");
    }
    appToken = data.token;
    sessionStorage.setItem("salehAiAppToken", appToken);
    pairingCodeInput.value = "";
    setChatConnection(true, "اتصال امن برقرار است");
    message.textContent = "اتصال امن برقرار شد. اکنون می‌توانی سؤال بپرسی.";
  } catch (error) {
    appToken = "";
    sessionStorage.removeItem("salehAiAppToken");
    setChatConnection(false, "اتصال برقرار نیست");
    message.textContent = error.message || "خطا در اتصال امن.";
  } finally {
    connectButton.disabled = false;
  }
}

function addChatMessage(role, text) {
  const empty = chatMessages.querySelector(".chat-empty");
  if (empty) empty.remove();

  const bubble = document.createElement("div");
  bubble.className = "chat-bubble " + (role === "user" ? "user" : "assistant");
  const label = document.createElement("strong");
  label.textContent = role === "user" ? "شما" : "SALEH AI";
  const content = document.createElement("p");
  content.textContent = text;
  bubble.append(label, content);
  chatMessages.appendChild(bubble);
  chatMessages.scrollTop = chatMessages.scrollHeight;
}

async function sendChatMessage(rawText) {
  const text = String(rawText || "").trim();
  if (!text || chatRequestInProgress) return;

  if (!assistantAwake) {
    message.textContent = "ابتدا باید با اثر انگشت دستیار را بیدار کنی.";
    return;
  }
  if (!apiBaseUrl) {
    message.textContent = "ابتدا نشانی سرور هوش مصنوعی را وارد و ذخیره کن.";
    serverUrlInput.focus();
    return;
  }
  if (!appToken) {
    message.textContent = "ابتدا با کد اتصال خصوصی، اتصال امن را برقرار کن.";
    pairingCodeInput.focus();
    return;
  }

  addChatMessage("user", text);
  conversation.push({ role: "user", content: text });
  while (conversation.length > 10) conversation.shift();

  chatRequestInProgress = true;
  chatInput.value = "";
  renderState();
  message.textContent = "SALEH AI در حال فکرکردن است...";

  const controller = new AbortController();
  const timeoutId = setTimeout(() => controller.abort(), 50000);

  try {
    const response = await fetch(apiBaseUrl + "/api/chat", {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Authorization": "Bearer " + appToken
      },
      body: JSON.stringify({ messages: conversation, memories: typeof window.salehGetMemories === "function" ? window.salehGetMemories() : [] }),
      signal: controller.signal
    });
    const data = await response.json().catch(() => ({}));
    if (response.status === 401) {
      appToken = "";
      sessionStorage.removeItem("salehAiAppToken");
      setChatConnection(false, "نیازمند اتصال مجدد");
    }
    if (!response.ok) {
      throw new Error(data.error || "ارتباط با سرور ناموفق بود.");
    }
    if (typeof data.answer !== "string" || !data.answer.trim()) {
      throw new Error("پاسخ معتبری از سرور دریافت نشد.");
    }

    const answer = data.answer.trim();
    conversation.push({ role: "assistant", content: answer });
    while (conversation.length > 10) conversation.shift();
    addChatMessage("assistant", answer);
    message.textContent = "پاسخ دریافت شد.";
    if (window.SalehAndroid && typeof window.SalehAndroid.speakText === "function") {
      window.SalehAndroid.speakText(answer);
    }
  } catch (error) {
    const errorText = error && error.name === "AbortError"
      ? "زمان پاسخ‌گویی تمام شد؛ اتصال اینترنت و وضعیت سرور را بررسی کن."
      : (error && error.message) || "خطای نامشخص در ارتباط با هوش مصنوعی.";
    addChatMessage("assistant", errorText);
    message.textContent = errorText;
  } finally {
    clearTimeout(timeoutId);
    chatRequestInProgress = false;
    renderState();
  }
}

function requestBiometric(action) {
  if (biometricRequestInProgress) return;

  if (!window.SalehAndroid ||
      typeof window.SalehAndroid.requestBiometric !== "function") {
    message.textContent = "قابلیت اثر انگشت فقط در نسخه نصب‌شده اندروید در دسترس است.";
    return;
  }

  biometricRequestInProgress = true;
  renderState();
  message.textContent = "در انتظار تأیید اثر انگشت...";
  window.SalehAndroid.requestBiometric(action);
}

function normalizePersian(text) {
  return String(text || "")
    .replace(/[يى]/g, "ی")
    .replace(/ك/g, "ک")
    .replace(/[،.!؟?؛:]/g, " ")
    .replace(/\s+/g, " ")
    .trim()
    .toLowerCase();
}

function handleVoiceCommand(spokenText) {
  const normalized = normalizePersian(spokenText);
  const hasName = normalized.includes("صالح");
  const asksWake = normalized.includes("بیدار شو") ||
                   normalized.includes("بیدار") ||
                   normalized.includes("بیدارش");
  const asksSleep = normalized.includes("بخواب") ||
                    normalized.includes("خواب");

  if (hasName && asksWake && !assistantAwake) {
    requestBiometric("wake");
    return;
  }
  if (hasName && asksSleep && assistantAwake) {
    requestBiometric("sleep");
    return;
  }
  if (assistantAwake) {
    sendChatMessage(spokenText);
    return;
  }

  message.textContent = "برای پرسیدن سؤال، ابتدا بگو «صالح، بیدار شو» و اثر انگشت را تأیید کن.";
}

window.onAssistantState = function(isAwake) {
  assistantAwake = Boolean(isAwake);
  renderState();
};

window.onBiometricResult = function(action, success, resultMessage) {
  biometricRequestInProgress = false;

  if (success && action === "wake") {
    assistantAwake = true;
  }
  if (success && action === "sleep") {
    assistantAwake = false;
    if (window.SalehAndroid && typeof window.SalehAndroid.stopSpeaking === "function") {
      window.SalehAndroid.stopSpeaking();
    }
  }

  renderState();
  message.textContent = resultMessage || (success ? "تأیید شد." : "تأیید انجام نشد.");
};

window.onVoiceStatus = function(statusMessage) {
  const text = statusMessage || "در حال دریافت فرمان صوتی...";
  message.textContent = text;

  if (text.includes("شنود آشکار فعال شد") || text.includes("شنود دائمی فعال است")) {
    listenerActive = true;
    localStorage.setItem("listenerActive", "true");
    renderState();
  } else if (text.includes("شنود متوقف شد") || text.includes("شنود متوقف است")) {
    listenerActive = false;
    localStorage.setItem("listenerActive", "false");
    renderState();
  }
};

window.onVoiceResult = function(success, spokenText, resultMessage) {
  setVoiceBusy(false);
  if (!success) {
    message.textContent = resultMessage || "فرمان صوتی دریافت نشد.";
    return;
  }
  handleVoiceCommand(spokenText);
};

listenerButton.addEventListener("click", function() {
  if (!window.SalehAndroid ||
      typeof window.SalehAndroid.startWakeListener !== "function") {
    message.textContent = "شنود دائمی فقط در نسخه نصب‌شده اندروید در دسترس است.";
    return;
  }
  message.textContent = "در حال فعال‌سازی سرویس و آماده‌سازی مدل فارسی...";
  window.SalehAndroid.startWakeListener();
});

stopListenerButton.addEventListener("click", function() {
  if (!window.SalehAndroid ||
      typeof window.SalehAndroid.stopWakeListener !== "function") {
    message.textContent = "توقف سرویس فقط در نسخه نصب‌شده اندروید در دسترس است.";
    return;
  }
  window.SalehAndroid.stopWakeListener();
});

voiceButton.addEventListener("click", function() {
  if (voiceRequestInProgress || biometricRequestInProgress || chatRequestInProgress) return;
  if (!window.SalehAndroid ||
      typeof window.SalehAndroid.startVoiceRecognition !== "function") {
    message.textContent = "فرمان صوتی فقط در نسخه نصب‌شده اندروید در دسترس است.";
    return;
  }
  setVoiceBusy(true);
  message.textContent = "در حال آماده‌سازی میکروفون...";
  window.SalehAndroid.startVoiceRecognition();
});

wakeButton.addEventListener("click", function() {
  requestBiometric("wake");
});

sleepButton.addEventListener("click", function() {
  requestBiometric("sleep");
});

saveServerButton.addEventListener("click", saveServerUrl);
connectButton.addEventListener("click", connectToServer);

chatForm.addEventListener("submit", function(event) {
  event.preventDefault();
  sendChatMessage(chatInput.value);
});

stopSpeechButton.addEventListener("click", function() {
  if (window.SalehAndroid && typeof window.SalehAndroid.stopSpeaking === "function") {
    window.SalehAndroid.stopSpeaking();
    message.textContent = "پخش صدا متوقف شد.";
  }
});

const savedServer = normalizeServerUrl(localStorage.getItem("salehAiServerUrl") || "");
if (savedServer) {
  apiBaseUrl = savedServer;
  serverUrlInput.value = savedServer;
  setChatConnection(Boolean(appToken), appToken ? "اتصال امن برقرار است" : "نیازمند اتصال امن");
} else {
  setChatConnection(false, "سرور تنظیم نشده");
}

renderState();
