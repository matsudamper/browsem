'use strict';

browser.browserAction.onClicked.addListener(async function (tab) {
  try {
    await browser.tabs.executeScript(tab.id, { file: 'request.js' });
  } catch (error) {
    console.warn('bitwarden-request: このページでは実行できない', error);
  }
});
