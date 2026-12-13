/**
 * Scheduled Messages — email server for the daily text summary.
 *
 * The app POSTs the day's summary here and this script emails it from your Google account
 * to the addresses listed in this spreadsheet. Any email address works (Yahoo, Outlook,
 * work...), not just Gmail.
 *
 * The spreadsheet:
 *   Recipients tab   A: Email   B: Send (checkbox)   C: Note
 *     Every row with Send checked gets the summary. Uncheck a row to pause it.
 *     Only addresses on this tab can ever be emailed: if the app asks for specific
 *     addresses ("to"), any that aren't listed here are ignored.
 *   Log tab          one row per email sent (time, subject, recipients, result).
 *   Both tabs are created by running setup once.
 *
 * Setup:
 *   1. Create a Google Sheet (sheets.new) and name it, e.g. "Text summary mailer".
 *   2. Extensions → Apps Script. Replace everything in Code.gs with this file and Save.
 *   3. Project Settings → Script properties → add TOKEN = <a long random secret>
 *      (the same value goes in the app).
 *   4. Pick setup in the function menu → Run, and approve the permissions
 *      (read this spreadsheet, send email as you). It creates the Recipients and Log tabs.
 *   5. In the sheet, add your addresses on the Recipients tab and check Send.
 *   6. Back in the editor, run testEmail: every checked address should get a test email.
 *   7. Deploy → New deployment → type Web app
 *        Execute as: Me
 *        Who has access: Anyone
 *      Copy the /exec URL into the app: Summary → Daily summary → Email.
 *   8. After editing this code later, use Deploy → Manage deployments → Edit →
 *      Version: New version, so the /exec URL stays the same. Editing the sheet needs no redeploy.
 *
 * The app sends JSON:  { "token": "...", "subject": "...", "text": "...", "html": "...", "to": optional }
 * and gets back:       { "ok": true, "sent": ["a@x.com", ...], "remaining": 97 }  or  { "ok": false, "error": "..." }
 *
 * Apps Script can send about 100 emails a day from a personal Google account; each
 * recipient counts as one.
 */

const RECIPIENTS_TAB = 'Recipients';
const LOG_TAB = 'Log';
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function doPost(e) {
  let subject = '';
  try {
    const token = PropertiesService.getScriptProperties().getProperty('TOKEN');
    const body = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    if (!token || body.token !== token) return json_({ ok: false, error: 'bad token' });

    subject = String(body.subject || 'Text summary').slice(0, 250);
    const allowed = recipients_();
    let to = allowed.filter(r => r.send).map(r => r.email);
    if (body.to) {
      // The app may name addresses, but only ones on the Recipients tab are used.
      const asked = (Array.isArray(body.to) ? body.to : [body.to]).map(a => String(a).trim().toLowerCase());
      const listed = new Set(allowed.map(r => r.email));
      to = asked.filter(a => listed.has(a));
    }
    if (to.length === 0) {
      log_(subject, '', 'no recipients');
      return json_({ ok: false, error: 'no recipients: add an address on the Recipients tab and check Send' });
    }

    const options = { name: 'Scheduled Messages' };
    if (body.html) options.htmlBody = String(body.html);
    to.forEach(addr => MailApp.sendEmail(addr, subject, String(body.text || ''), options));
    log_(subject, to.join(', '), 'sent');
    return json_({ ok: true, sent: to, remaining: MailApp.getRemainingDailyQuota() });
  } catch (err) {
    try { log_(subject, '', 'error: ' + err); } catch (ignored) {}
    return json_({ ok: false, error: String(err) });
  }
}

/** Opening the /exec URL in a browser just confirms the script is deployed. */
function doGet() {
  return json_({ ok: true, service: 'summary-mailer' });
}

/** Run once: creates the Recipients and Log tabs, and approves the permissions. */
function setup() {
  const ss = SpreadsheetApp.getActive();
  let sheet = ss.getSheetByName(RECIPIENTS_TAB);
  if (!sheet) {
    sheet = ss.insertSheet(RECIPIENTS_TAB, 0);
    sheet.getRange('A1:C1').setValues([['Email', 'Send', 'Note']]).setFontWeight('bold');
    sheet.setFrozenRows(1);
    sheet.getRange('B2:B100').insertCheckboxes();
    sheet.setColumnWidth(1, 260);
    sheet.setColumnWidth(3, 260);
  }
  let log = ss.getSheetByName(LOG_TAB);
  if (!log) {
    log = ss.insertSheet(LOG_TAB);
    log.getRange('A1:D1').setValues([['Time', 'Subject', 'Recipients', 'Result']]).setFontWeight('bold');
    log.setFrozenRows(1);
  }
  Logger.log('Ready. Add addresses on the ' + RECIPIENTS_TAB + ' tab and check Send.');
}

/** Run from the editor to check every checked address gets email. */
function testEmail() {
  const to = recipients_().filter(r => r.send).map(r => r.email);
  if (to.length === 0) throw new Error('Add an address on the Recipients tab and check Send first.');
  to.forEach(addr => MailApp.sendEmail(addr, 'Summary mailer test', 'The summary mailer can send you email.', { name: 'Scheduled Messages' }));
  log_('Summary mailer test', to.join(', '), 'sent');
  Logger.log('Sent a test email to ' + to.join(', '));
}

/** Valid addresses on the Recipients tab, lower-cased, with their Send checkbox. */
function recipients_() {
  const sheet = SpreadsheetApp.getActive().getSheetByName(RECIPIENTS_TAB);
  if (!sheet || sheet.getLastRow() < 2) return [];
  const seen = new Set();
  return sheet.getRange(2, 1, sheet.getLastRow() - 1, 2).getValues()
    .map(([email, send]) => ({ email: String(email).trim().toLowerCase(), send: send === true || /^(y|yes|true|x)$/i.test(String(send).trim()) }))
    .filter(r => EMAIL_RE.test(r.email) && !seen.has(r.email) && seen.add(r.email));
}

function log_(subject, to, result) {
  const log = SpreadsheetApp.getActive().getSheetByName(LOG_TAB);
  if (log) log.appendRow([new Date(), subject, to, result]);
}

function json_(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj)).setMimeType(ContentService.MimeType.JSON);
}
