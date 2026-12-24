import { useCallback, useState } from "react";

export type PebbleTheme = "dark" | "light";
const STORAGE_KEY = "pebble.ui.theme";

function readTheme(): PebbleTheme {
  try {
    return typeof window !== "undefined" &&
      window.localStorage.getItem(STORAGE_KEY) === "light"
      ? "light" : "dark";
  } catch {
    return "dark";
  }
}

export function usePebbleTheme() {
  const [theme, setTheme] = useState<PebbleTheme>(readTheme);

  const toggleTheme = useCallback(() => {
    setTheme(previous => {
      const next = previous === "dark" ? "light" : "dark";
      return next;
    });
  }, []);

  return { theme, toggleTheme, setTheme };
}

// Call from an effect that depends on theme. Storage failure must not block UI.
export function persistPebbleTheme(theme: PebbleTheme): void {
  try {
    if (typeof window !== "undefined") {
      window.localStorage.setItem(STORAGE_KEY, theme);
    }
  } catch {
    // Theme still works for the current session.
  }
}
