import { create } from "zustand";

export type WorkspaceTab = "team" | "solver" | "results";
export type ThemeMode = "light" | "dark";

export const THEME_STORAGE_KEY = "hbr-planner-theme";

function readStoredTheme(): ThemeMode {
  if (typeof window === "undefined") {
    return "dark";
  }

  try {
    const storedTheme = window.localStorage.getItem(THEME_STORAGE_KEY);
    return storedTheme === "light" || storedTheme === "dark"
      ? storedTheme
      : "dark";
  } catch {
    return "dark";
  }
}

function persistTheme(theme: ThemeMode) {
  if (typeof window === "undefined") {
    return;
  }

  try {
    window.localStorage.setItem(THEME_STORAGE_KEY, theme);
  } catch {
    // 隐私模式或禁用存储时仅当前会话生效，不阻断界面主题切换。
  }
}

export function applyThemeToDocument(theme: ThemeMode) {
  if (typeof document === "undefined") {
    return;
  }

  document.documentElement.classList.toggle("dark", theme === "dark");
}

export interface UiState {
  activeTab: WorkspaceTab;
  theme: ThemeMode;
  setActiveTab: (tab: WorkspaceTab) => void;
  setTheme: (theme: ThemeMode) => void;
  toggleTheme: () => void;
}

const initialTheme = readStoredTheme();
applyThemeToDocument(initialTheme);

export const useUiStore = create<UiState>()((set, get) => ({
  activeTab: "team",
  theme: initialTheme,
  setActiveTab: (tab) => set({ activeTab: tab }),
  setTheme: (theme) => {
    applyThemeToDocument(theme);
    persistTheme(theme);
    set({ theme });
  },
  toggleTheme: () => {
    get().setTheme(get().theme === "dark" ? "light" : "dark");
  },
}));
