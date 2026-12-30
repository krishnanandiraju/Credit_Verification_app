/** Remembered conveniences only. Storage can be blocked, for example inside a sandboxed frame. */
const safe = <T>(f: () => T): T | null => { try { return f(); } catch { return null; } };
export const recall = (key: string, session = false) => safe(() => (session ? sessionStorage : localStorage).getItem(key));
export const remember = (key: string, value: string, session = false) => { safe(() => (session ? sessionStorage : localStorage).setItem(key, value)); };
