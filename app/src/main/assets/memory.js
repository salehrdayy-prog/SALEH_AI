"use strict";

(function () {
  const KEY = "salehAiLocalMemoriesV1";
  const input = document.getElementById("memoryInput");
  const saveButton = document.getElementById("saveMemoryButton");
  const clearButton = document.getElementById("clearMemoryButton");
  const list = document.getElementById("memoryList");
  if (!input || !saveButton || !clearButton || !list) return;

  function load() {
    try {
      const value = JSON.parse(localStorage.getItem(KEY) || "[]");
      return Array.isArray(value) ? value.filter(item => typeof item === "string").slice(0, 20) : [];
    } catch (_) { return []; }
  }
  let memories = load();

  function persist() {
    localStorage.setItem(KEY, JSON.stringify(memories));
    window.salehGetMemories = () => memories.slice();
    render();
  }
  function render() {
    list.replaceChildren();
    if (!memories.length) {
      const empty = document.createElement("p");
      empty.className = "chat-empty";
      empty.textContent = "هنوز نکته‌ای ذخیره نشده است.";
      list.appendChild(empty);
      return;
    }
    memories.forEach((value, index) => {
      const row = document.createElement("div");
      row.className = "memory-item";
      const content = document.createElement("p");
      content.textContent = value;
      const remove = document.createElement("button");
      remove.type = "button";
      remove.textContent = "حذف";
      remove.setAttribute("aria-label", "حذف یادداشت " + (index + 1));
      remove.addEventListener("click", () => {
        memories.splice(index, 1);
        persist();
      });
      row.append(content, remove);
      list.appendChild(row);
    });
  }
  saveButton.addEventListener("click", () => {
    const value = input.value.trim();
    if (!value) return;
    if (value.length > 300) return;
    if (memories.length >= 20) {
      const status = document.getElementById("message");
      if (status) status.textContent = "حافظه پر است؛ ابتدا یک یادداشت را حذف کن.";
      return;
    }
    if (memories.includes(value)) {
      input.value = "";
      return;
    }
    memories.push(value);
    input.value = "";
    persist();
    const status = document.getElementById("message");
    if (status) status.textContent = "یادداشت روی همین گوشی ذخیره شد.";
  });
  clearButton.addEventListener("click", () => {
    if (!memories.length) return;
    if (!window.confirm("همه یادداشت‌های حافظه از این برنامه پاک شوند؟")) return;
    memories = [];
    persist();
    const status = document.getElementById("message");
    if (status) status.textContent = "همه یادداشت‌های حافظه پاک شدند.";
  });
  window.salehGetMemories = () => memories.slice();
  render();
})();
