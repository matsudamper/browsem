(async function () {
  'use strict';

  const NATIVE_APP_ID = 'bitwardenRequest';
  const TEXT_INPUT_TYPES = ['text', 'email', 'tel', 'url', 'search', 'number'];
  const USERNAME_AUTOCOMPLETE_TOKENS = ['username', 'email'];
  const USERNAME_NAME_PATTERN = /user|login|mail|account|member|(^|[-_])id($|[-_])/i;

  function collectInputs(root, out) {
    root.querySelectorAll('*').forEach(function (el) {
      if (el instanceof HTMLInputElement) out.push(el);
      if (el.shadowRoot) collectInputs(el.shadowRoot, out);
    });
    return out;
  }

  function isFillable(el) {
    if (el.disabled || el.readOnly || el.getClientRects().length === 0) return false;
    return getComputedStyle(el).visibility === 'visible';
  }

  function autocompleteTokens(el) {
    return (el.getAttribute('autocomplete') || '').toLowerCase().split(/\s+/);
  }

  function isTextField(el) {
    return TEXT_INPUT_TYPES.includes(el.type);
  }

  function isPasswordField(el) {
    return el.type === 'password' && !autocompleteTokens(el).includes('new-password');
  }

  function hasUsernameAutocomplete(el) {
    return autocompleteTokens(el).some(function (token) {
      return USERNAME_AUTOCOMPLETE_TOKENS.includes(token);
    });
  }

  function looksLikeUsername(el) {
    return el.type === 'email' || USERNAME_NAME_PATTERN.test(el.name) || USERNAME_NAME_PATTERN.test(el.id);
  }

  function deepActiveElement() {
    let active = document.activeElement;
    while (active && active.shadowRoot && active.shadowRoot.activeElement) {
      active = active.shadowRoot.activeElement;
    }
    return active;
  }

  function findLoginFields(focused) {
    const inputs = collectInputs(document, []).filter(isFillable);
    const textFields = inputs.filter(isTextField);
    const passwords = inputs.filter(isPasswordField);

    const focusedUsername = textFields.find(function (el) {
      return el === focused && (hasUsernameAutocomplete(el) || looksLikeUsername(el));
    });
    // ID だけを先に入力するフォームを選んでいるときに、別のフォームのパスワード欄へ入力しない
    if (focusedUsername && !passwords.some(function (el) { return el.form === focusedUsername.form; })) {
      return { username: focusedUsername, password: null };
    }

    const password = passwords.find(function (el) { return el === focused; }) ||
      passwords.find(function (el) { return focused && focused.form && el.form === focused.form; }) ||
      passwords[0] ||
      null;

    if (password) {
      const candidates = textFields.filter(function (el) { return el.form === password.form; });
      const precedingFields = candidates.filter(function (el) {
        return inputs.indexOf(el) < inputs.indexOf(password);
      });
      const username = candidates.find(hasUsernameAutocomplete) ||
        precedingFields[precedingFields.length - 1] ||
        null;
      return { username: username, password: password };
    }

    const username = textFields.find(function (el) { return el === focused; }) ||
      textFields.find(hasUsernameAutocomplete) ||
      textFields.find(looksLikeUsername) ||
      null;
    return { username: username, password: null };
  }

  function setFieldValue(el, value) {
    // React などは要素自身の value を差し替えて変更を検知するため、prototype の setter を直接呼ぶ
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, value);
    el.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
    el.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
    return el.isConnected && el.value !== '';
  }

  function fill(fields, credentials) {
    const results = [];
    if (fields.username && credentials.username) {
      results.push(setFieldValue(fields.username, credentials.username));
    }
    if (fields.password && credentials.password) {
      results.push(setFieldValue(fields.password, credentials.password));
    }
    return results.length > 0 && results.every(Boolean);
  }

  // アプリの画面が前に出るとページのフォーカスが外れるため、応答を待つ前に控える
  const focused = deepActiveElement();
  const response = await browser.runtime.sendNativeMessage(NATIVE_APP_ID, { action: 'request' });
  const credentials = JSON.parse(response);
  if (!credentials) return;
  const filled = fill(findLoginFields(focused), credentials);
  await browser.runtime.sendNativeMessage(NATIVE_APP_ID, { action: 'fillResult', filled: filled });
})().catch(function (error) {
  console.warn('bitwarden-request: 失敗', error);
});
