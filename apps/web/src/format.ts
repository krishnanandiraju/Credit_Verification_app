/** Display helpers. Indian number grouping, IST timestamps, masking. */

const rupees = new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR", maximumFractionDigits: 2, minimumFractionDigits: 0 });
const stamp = new Intl.DateTimeFormat("en-IN", {
  timeZone: "Asia/Kolkata", day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false,
});
const minute = new Intl.DateTimeFormat("en-IN", {
  timeZone: "Asia/Kolkata", day: "2-digit", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", hour12: false,
});
const day = new Intl.DateTimeFormat("en-IN", { timeZone: "Asia/Kolkata", day: "2-digit", month: "short", year: "numeric" });

export const NONE = "—";

/** 1234567 -> ₹12,34,567 */
export function inr(amount: number | null | undefined): string {
  return amount === null || amount === undefined || !Number.isFinite(amount) ? NONE : rupees.format(amount);
}
export function dateTime(iso: string | null | undefined): string {
  return iso ? stamp.format(new Date(iso)) : NONE;
}
/** Without seconds, for dense tables. The audit trail keeps seconds. */
export function shortTime(iso: string | null | undefined): string {
  return iso ? minute.format(new Date(iso)) : NONE;
}
/** "12 min ago" up to a day, then the date. */
export function ago(iso: string): string {
  const min = Math.round((Date.now() - Date.parse(iso)) / 60_000);
  return min < 1 ? "Just now" : min < 60 ? `${min} min ago` : min < 1440 ? `${Math.floor(min / 60)} h ago` : date(iso);
}
export function date(iso: string | null | undefined): string {
  return iso ? day.format(new Date(iso)) : NONE;
}

/** ABCPX1234Z -> XXXXXX234Z (last 4 kept). */
export function maskTail(value: string | null | undefined, keep = 4): string {
  if (!value) return NONE;
  return value.length <= keep ? "X".repeat(value.length) : "X".repeat(value.length - keep) + value.slice(-keep);
}
/** Only the last 4 digits are ever stored (ADR-0005), so there is nothing more to reveal. */
export function aadhaar(last4: string | null | undefined): string {
  return last4 ? `XXXX XXXX ${last4}` : NONE;
}

/** Catches identifiers typed into free text: PAN, or 9 or more digits in a row (Aadhaar, account, mobile). */
export function containsIdentifier(text: string): boolean {
  return /\b[A-Z]{5}\d{4}[A-Z]\b/i.test(text) || /\d(?:[\s-]?\d){8,}/.test(text);
}

/** The API returns the sign-in system's user ID, not a name. Shorten it so it fits; a user directory is a listed gap. */
export function person(userId: string): string {
  return /^[0-9a-f]{8}-[0-9a-f-]{27}$/i.test(userId) ? `User ${userId.slice(0, 8)}` : userId;
}

export function humanise(code: string): string {
  const s = code.replaceAll("_", " ").toLowerCase();
  return (s.charAt(0).toUpperCase() + s.slice(1))
    .replace(/\bkyc\b/gi, "KYC").replace(/\baadhaar\b/gi, "Aadhaar").replace(/\bpan\b/gi, "PAN").replace(/\bgst\b/gi, "GST").replace(/\bdpd\b/gi, "DPD").replace(/\brc\b/gi, "RC").replace(/\bpii\b/gi, "PII");
}
