"use strict";

const statusTitle = document.getElementById("statusTitle");
const statusText = document.getElementById("statusText");
const statusPill = document.getElementById("statusPill");
const message = document.getElementById("message");
const wakeButton = document.getElementById("wakeButton");
const sleepButton = document.getElementById("sleepButton");

let assistantAwake = false;
let requestInProgress = false;

function renderState() {
  if (assistantAwake) {
    statusTitle.textContent = "دستیار فعال است";
    statusText.textContent = "تأیید اثر انگشت انجام شد. در این نسخه فقط وضعیت نمایشی فعال شده و شنود صوتی وجود ندارد.";
    statusPill.textContent = "● فعال";
    statusPill.className = "status-pill awake";
    wakeButton.disabled = true;
    sleepButton.disabled = false;
  } else {
    statusTitle.textContent = "دستیار خواب است";
    statusText.textContent = "برای فعال‌سازی، دکمه بیدارباش را بزن و اثر انگشت را تأیید کن.";
    statusPill.textContent = "● خواب";
    statusPill.className = "status-pill asleep";
    wakeButton.disabled = false;
    sleepButton.disabled = true;
  }
}

function requestBiometric(action) {
  if (requestInProgress) return;
  if (!window.SalehAndroid || typeof window.SalehAndroid.requestBiometric !== "function") {
    message.textContent = "قابلیت اثر انگشت فقط در نسخه نصب‌شده اندروید در دسترس است.";
    return;
  }
  requestInProgress = true;
  wakeButton.disabled = true;
  sleepButton.disabled = true;
  message.textContent = "در انتظار تأیید اثر انگشت...";
  window.SalehAndroid.requestBiometric(action);
}

window.onBiometricResult = function(action, success, resultMessage) {
  requestInProgress = false;
  if (success && action === "wake") assistantAwake = true;
  if (success && action === "sleep") assistantAwake = false;
  renderState();
  message.textContent = resultMessage || (success ? "تأیید شد." : "تأیید انجام نشد.");
};

wakeButton.addEventListener("click", () => requestBiometric("wake"));
sleepButton.addEventListener("click", () => requestBiometric("sleep"));
renderState();
