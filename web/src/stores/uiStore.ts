import { create } from "zustand";

export type WorkspaceTab = "team" | "solver" | "results";

interface UiState {
  activeTab: WorkspaceTab;
  setActiveTab: (tab: WorkspaceTab) => void;
}

export const useUiStore = create<UiState>()((set) => ({
  activeTab: "team",
  setActiveTab: (tab) => set({ activeTab: tab }),
}));
