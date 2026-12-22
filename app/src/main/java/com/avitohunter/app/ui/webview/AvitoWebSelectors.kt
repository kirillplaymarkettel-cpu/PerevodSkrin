package com.avitohunter.app.ui.webview

object AvitoWebSelectors {

    const val JS_BRIDGE_NAME = "AvitoHunterBridge"
    const val AVITO_LOGIN_URL = "https://m.avito.ru/profile"
    const val AVITO_PACKAGE_NAME = "com.avito.android"

    val ALLOWED_AVITO_HOSTS: Set<String> = setOf(
        "avito.ru",
        "www.avito.ru",
        "m.avito.ru",
        "mobile.avito.ru"
    )

    val WRITE_BUTTON_SELECTORS: List<String> = listOf(
        "[data-marker='messenger-button/button']",
        "[data-marker='item-contact-bar/write-button']",
        "[data-marker='contact-bar/write-button']",
        "[data-marker='item-actions/write-button']",
        "a[href*='/profile/messenger']",
        "button[data-marker*='messenger']",
        "button[data-marker*='write']"
    )

    val MESSAGE_INPUT_SELECTORS: List<String> = listOf(
        "[data-marker='reply/input']",
        "textarea[data-marker*='reply']",
        "textarea[data-marker*='message']",
        "textarea[placeholder*='Написать']",
        "textarea[placeholder*='сообщение']",
        "div[contenteditable='true'][role='textbox']",
        "form textarea"
    )

    val SEND_BUTTON_SELECTORS: List<String> = listOf(
        "[data-marker='reply/send']",
        "button[data-marker*='send']",
        "button[aria-label*='Отправить']",
        "button[title*='Отправить']",
        "button[type='submit'][data-marker*='reply']"
    )

    val LOGIN_FORM_SELECTORS: List<String> = listOf(
        "[data-marker='login-form']",
        "form[action*='login']",
        "input[name='login']"
    )

    fun isAllowedAvitoUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val trimmed = url.trim()
        val withoutScheme = when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> trimmed.substring(7)
            else -> return false
        }
        val host = withoutScheme.substringBefore('/').substringBefore('?').lowercase()
        return host in ALLOWED_AVITO_HOSTS || host.endsWith(".avito.ru")
    }

    fun escapeJsString(raw: String): String = buildString(raw.length + 16) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\'' -> append("\\'")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                '<' -> append("\\u003C")
                '>' -> append("\\u003E")
                else -> append(ch)
            }
        }
    }

    private fun toJsStringArray(items: List<String>): String =
        items.joinToString(prefix = "[", postfix = "]", separator = ",") { "\"${escapeJsString(it)}\"" }

    fun buildOpenChatScript(): String {
        val loginArr = toJsStringArray(LOGIN_FORM_SELECTORS)
        val inputArr = toJsStringArray(MESSAGE_INPUT_SELECTORS)
        val writeArr = toJsStringArray(WRITE_BUTTON_SELECTORS)

        return """
            (function() {
              try {
                function notify(type, detail) {
                  if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onJsEvent) {
                    window.$JS_BRIDGE_NAME.onJsEvent(type, detail || "");
                  }
                }
                function findVisible(selectors) {
                  for (var i = 0; i < selectors.length; i++) {
                    var el = document.querySelector(selectors[i]);
                    if (el && (el.offsetParent !== null || el.getClientRects().length > 0)) {
                      return el;
                    }
                  }
                  return null;
                }
                var loginSelectors = $loginArr;
                if (location.pathname.indexOf('/login') !== -1 || findVisible(loginSelectors)) {
                  notify("AUTH_REQUIRED", "login_page");
                  return;
                }
                var inputSelectors = $inputArr;
                if (findVisible(inputSelectors)) {
                  notify("ALREADY_IN_CHAT", "input_visible");
                  return;
                }
                var writeSelectors = $writeArr;
                var btn = findVisible(writeSelectors);
                if (!btn) {
                  var buttons = document.querySelectorAll('button, a');
                  for (var j = 0; j < buttons.length; j++) {
                    var txt = (buttons[j].innerText || "").trim().toLowerCase();
                    if ((txt === 'написать' || txt.indexOf('написать сообщение') !== -1) &&
                        buttons[j].getClientRects().length > 0) {
                      btn = buttons[j];
                      break;
                    }
                  }
                }
                if (btn) {
                  btn.click();
                  notify("CHAT_BUTTON_CLICKED", "clicked");
                } else {
                  notify("SELECTOR_NOT_FOUND", "write_button");
                }
              } catch (e) {
                if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onJsEvent) {
                  window.$JS_BRIDGE_NAME.onJsEvent("SCRIPT_ERROR", String(e));
                }
              }
            })();
        """.trimIndent()
    }

    fun buildInsertMessageScript(messageText: String): String {
        val loginArr = toJsStringArray(LOGIN_FORM_SELECTORS)
        val inputArr = toJsStringArray(MESSAGE_INPUT_SELECTORS)
        val escapedMessage = escapeJsString(messageText)

        return """
            (function() {
              try {
                function notify(type, detail) {
                  if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onJsEvent) {
                    window.$JS_BRIDGE_NAME.onJsEvent(type, detail || "");
                  }
                }
                function findVisible(selectors) {
                  for (var i = 0; i < selectors.length; i++) {
                    var el = document.querySelector(selectors[i]);
                    if (el && (el.offsetParent !== null || el.getClientRects().length > 0)) {
                      return el;
                    }
                  }
                  return null;
                }
                var loginSelectors = $loginArr;
                if (location.pathname.indexOf('/login') !== -1 || findVisible(loginSelectors)) {
                  notify("AUTH_REQUIRED", "login_required");
                  return;
                }
                var inputEl = findVisible($inputArr);
                if (!inputEl) {
                  notify("SELECTOR_NOT_FOUND", "message_input");
                  return;
                }
                var text = "$escapedMessage";
                inputEl.focus();
                var tag = (inputEl.tagName || "").toUpperCase();
                if (tag === "TEXTAREA" || tag === "INPUT") {
                  var proto = tag === "TEXTAREA"
                    ? window.HTMLTextAreaElement.prototype
                    : window.HTMLInputElement.prototype;
                  var descriptor = Object.getOwnPropertyDescriptor(proto, "value");
                  if (descriptor && descriptor.set) {
                    descriptor.set.call(inputEl, text);
                  } else {
                    inputEl.value = text;
                  }
                  inputEl.dispatchEvent(new Event("input", { bubbles: true }));
                  inputEl.dispatchEvent(new Event("change", { bubbles: true }));
                } else {
                  inputEl.textContent = text;
                  inputEl.dispatchEvent(new Event("input", { bubbles: true }));
                  inputEl.dispatchEvent(new Event("change", { bubbles: true }));
                }
                notify("TEXT_INSERTED", "ok");
              } catch (e) {
                if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onJsEvent) {
                  window.$JS_BRIDGE_NAME.onJsEvent("SCRIPT_ERROR", String(e));
                }
              }
            })();
        """.trimIndent()
    }

    fun buildClickSendScript(): String {
        val inputArr = toJsStringArray(MESSAGE_INPUT_SELECTORS)
        val sendArr = toJsStringArray(SEND_BUTTON_SELECTORS)

        return """
            (function() {
              try {
                function notify(type, detail) {
                  if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onJsEvent) {
                    window.$JS_BRIDGE_NAME.onJsEvent(type, detail || "");
                  }
                }
                function findVisible(selectors) {
                  for (var i = 0; i < selectors.length; i++) {
                    var el = document.querySelector(selectors[i]);
                    if (el && (el.offsetParent !== null || el.getClientRects().length > 0)) {
                      return el;
                    }
                  }
                  return null;
                }
                var inputEl = findVisible($inputArr);
                var currentVal = inputEl
                  ? ((inputEl.value !== undefined ? inputEl.value : inputEl.textContent) || "").trim()
                  : "";
                if (!currentVal) {
                  notify("SELECTOR_NOT_FOUND", "empty_input_before_send");
                  return;
                }
                var sendBtn = findVisible($sendArr);
                if (sendBtn && !sendBtn.disabled) {
                  sendBtn.click();
                  notify("MESSAGE_SENT", "sent");
                } else {
                  notify("SELECTOR_NOT_FOUND", "send_button");
                }
              } catch (e) {
                if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onJsEvent) {
                  window.$JS_BRIDGE_NAME.onJsEvent("SCRIPT_ERROR", String(e));
                }
              }
            })();
        """.trimIndent()
    }
}
