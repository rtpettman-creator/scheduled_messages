/**
 * Scheduled Texts — message source for the Android app.
 *
 * Setup (in a script bound to your Google Sheet: Extensions → Apps Script):
 *   1. Paste this file in.
 *   2. Project Settings → Script properties → add TOKEN = <a long random secret>.
 *   3. Deploy → New deployment → Web app
 *        Execute as: Me
 *        Who has access: Anyone
 *      Copy the /exec URL into the app's source.
 *   4. After editing, use Deploy → Manage deployments → Edit → New version
 *      so the /exec URL stays the same.
 *
 * The app calls:  <exec URL>?fn=<name>&token=<secret>[&any=extra&params=...]
 * and expects JSON in one of two shapes:
 *
 *   One message for the schedule's recipient group:
 *     { "message": "..." }              (blank message or "send": false = skip)
 *
 *   Each entry decides who gets what (the schedule's group is not used):
 *     { "messages": [
 *         { "to": "+15551234567", "name": "Rachel", "text": "..." },          // separate SMS
 *         { "to": ["+15551234567", "+15557654321"], "name": "Bishopric",     // one group MMS
 *           "text": "..." }
 *     ] }
 *     An empty "messages" list means nothing to send this time.
 */

/** Only functions listed here can be called from the URL. */
const HANDLERS = {
  // Reads one cell. Override with extra params in the app: sheet=Messages, cell=B2
  weeklyReminder: (p) => cell(p.sheet || 'Messages', p.cell || 'B2'),

  // Example: a different cell for a second schedule
  eventReminder: (p) => cell(p.sheet || 'Messages', p.cell || 'B3'),
};

function doGet(e) {
  const p = (e && e.parameter) || {};
  const expected = PropertiesService.getScriptProperties().getProperty('TOKEN');
  if (!expected || p.token !== expected) return json({ error: 'unauthorized' });

  const handler = HANDLERS[p.fn];
  if (!handler) return json({ error: 'unknown fn: ' + p.fn });

  try {
    const message = String(handler(p) || '').trim();
    return json({ message: message, send: message.length > 0 });
  } catch (err) {
    return json({ error: String(err) });
  }
}

function cell(sheetName, a1) {
  const sheet = SpreadsheetApp.getActive().getSheetByName(sheetName);
  if (!sheet) throw new Error('No sheet named ' + sheetName);
  return sheet.getRange(a1).getDisplayValue();
}

function json(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}

/** Run this from the editor to check a handler before deploying. */
function testDoGet() {
  const token = PropertiesService.getScriptProperties().getProperty('TOKEN');
  Logger.log(doGet({ parameter: { fn: 'weeklyReminder', token: token } }).getContent());
}
