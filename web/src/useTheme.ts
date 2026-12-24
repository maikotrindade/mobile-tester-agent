import { useSyncExternalStore } from 'react';

export type Theme = 'light' | 'dark';

const STORAGE_KEY = 'theme';
const listeners = new Set<() => void>();

const systemQuery = () => window.matchMedia?.('(prefers-color-scheme: dark)');

function storedTheme(): Theme | null {
  const stored = localStorage.getItem(STORAGE_KEY);
  return stored === 'light' || stored === 'dark' ? stored : null;
}

function currentTheme(): Theme {
  return storedTheme() ?? (systemQuery()?.matches ? 'dark' : 'light');
}

function apply() {
  document.documentElement.setAttribute('data-theme', currentTheme());
  listeners.forEach((notify) => notify());
}

function subscribe(notify: () => void) {
  listeners.add(notify);
  // Follows the system until the user picks a theme.
  const query = systemQuery();
  query?.addEventListener('change', apply);
  return () => {
    listeners.delete(notify);
    query?.removeEventListener('change', apply);
  };
}

export function useTheme() {
  const theme = useSyncExternalStore(subscribe, currentTheme);

  const toggleTheme = () => {
    localStorage.setItem(STORAGE_KEY, theme === 'light' ? 'dark' : 'light');
    apply();
  };

  return { theme, toggleTheme };
}
