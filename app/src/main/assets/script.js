"use strict";

const statusTitle = document.getElementById("statusTitle");
const statusText = document.getElementById("statusText");
const statusPill = document.getElementById("statusPill");
const message = document.getElementById("message");
const voiceButton = document.getElementById("voiceButton");
const wakeButton = document.getElementById("wakeButton");
const sleepButton = document.getElementById("sleepButton");

let assistantAwake = false;
let biometricRequestInProgress = false;
let voiceRequestInProgress = false;

function renderState() {
  if (assistantAwake) {
    statusTitle.textContent = "دستیار فعال است";
    statusText.textContent = "احراز هویت انجام شده است. برای غیرفعال‌سازی، فرمان خواب یا دکمه خواب را استفاده کن.";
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
}

function setVoiceBusy(busy) {
  voiceRequestInProgress = busy;
  voiceButton.disabled = busy;
}

function requestBiometric(action) {
  if (biometricRequestInProgress) return;

  if (!window.SalehAndroid ||
      typeof window.SalehAndroid.requestBiometric !== "function") {
    message.textContent = "قابلیت اثر انگشت فقط در نسخه نصب‌شده اندروید در دسترس است.";
    return;
  }

  biometricRequestInProgress = true;
  wakeButton.disabled = true;
  sleepButton.disabled = true;
  voiceButton.disabled = true;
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
  message.textContent = "شنیدم: «" + spokenText + "»";

  const hasName = normalized.includes("صالح");
  const asksWake = normalized.includes("بیدار شو") ||
                   normalized.includes("بیدار") ||
                   normalized.includes("بیدارش");
  const asksSleep = normalized.includes("بخواب") ||
                    normalized.includes("خواب");

  if (hasName && asksWake) {
    requestBiometric("wake");
    return;
  }

  if (hasName && asksSleep) {
    requestBiometric("sleep");
    return;
  }

  message.textContent = "این فرمان را هنوز نمی‌شناسم. فعلاً بگو «صالح، بیدار شو» یا «صالح، بخواب».";
}

window.onBiometricResult = function(action, success, resultMessage) {
  biometricRequestInProgress = false;

  if (success && action === "wake") assistantAwake = true;
  if (success && action === "sleep") assistantAwake = false;

  renderState();
  voiceButton.disabled = voiceRequestInProgress;
  message.textContent = resultMessage || (success ? "تأیید شد." : "تأیید انجام نشد.");
};

window.onVoiceStatus = function(statusMessage) {
  message.textContent = statusMessage || "در حال دریافت فرمان صوتی...";
};

window.onVoiceResult = function(success, spokenText, resultMessage) {
  setVoiceBusy(false);

  if (!success) {
    message.textContent = resultMessage || "فرمان صوتی دریافت نشد.";
    return;
  }

  handleVoiceCommand(spokenText);
};

voiceButton.addEventListener("click", function() {
  if (voiceRequestInProgress || biometricRequestInProgress) return;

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

renderState();
