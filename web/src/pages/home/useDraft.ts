import { useCallback, useEffect, useRef, useState } from 'react';
import { newDraft, saveDraft, type Draft, type Scenario } from './scenarios';

export type SaveState = 'idle' | 'saving' | 'saved' | 'error';

const SAVE_DELAY = 600;

// Kept outside the component so a trip to Settings does not close the open scenario.
let openDraft: Draft | null = null;
const savedIds = new Set<string>();
let lastFailed: Draft | null = null;

export function useDraft() {
  const [draft, setDraft] = useState<Draft | null>(openDraft);
  const [saveState, setSaveState] = useState<SaveState>('idle');
  const [failed, setFailedState] = useState<Draft | null>(lastFailed);
  const pending = useRef<{ draft: Draft; timer: number } | null>(null);

  const setFailed = (next: Draft | null) => {
    lastFailed = next;
    setFailedState(next);
  };

  const save = useCallback(async (next: Draft) => {
    const isNew = !savedIds.has(next.id);
    if (isNew && !next.goal.trim() && next.steps.length === 0) {
      setSaveState('idle');
      return;
    }
    savedIds.add(next.id);
    try {
      await saveDraft(next, isNew);
      // Ignore the answer when a newer edit is waiting or another scenario is open.
      if (openDraft === next) setSaveState('saved');
      if (lastFailed?.id === next.id) setFailed(null);
    } catch (err) {
      console.error('Failed to save scenario:', err);
      if (isNew) savedIds.delete(next.id);
      if (openDraft?.id === next.id) setSaveState('error');
      setFailed(next);
    }
  }, []);

  const flush = useCallback(async () => {
    if (!pending.current) return;
    const { draft: next, timer } = pending.current;
    window.clearTimeout(timer);
    pending.current = null;
    await save(next);
  }, [save]);

  useEffect(() => {
    const onHide = () => void flush();
    window.addEventListener('pagehide', onHide);
    return () => {
      window.removeEventListener('pagehide', onHide);
      void flush();
    };
  }, [flush]);

  const show = (next: Draft | null) => {
    void flush();
    openDraft = next;
    setDraft(next);
    setSaveState('idle');
  };

  const edit = (changes: Partial<Draft>) => {
    if (!openDraft) return;
    const next = { ...openDraft, ...changes };
    openDraft = next;
    setDraft(next);
    setSaveState('saving');
    if (pending.current) window.clearTimeout(pending.current.timer);
    pending.current = { draft: next, timer: window.setTimeout(() => void flush(), SAVE_DELAY) };
  };

  return {
    draft,
    saveState,
    /** The last scenario that could not be saved, which may no longer be the open one. */
    failed,
    retry: () => {
      if (!failed) return;
      const latest = openDraft?.id === failed.id ? openDraft : failed;
      if (openDraft === latest) setSaveState('saving');
      void save(latest);
    },
    edit,
    flush,
    create: () => show(newDraft()),
    open: ({ id, goal, steps }: Scenario) => {
      savedIds.add(id);
      show({ id, goal, steps });
    },
    /** Closes a deleted scenario and drops any save still waiting for it. */
    discard: (id: string) => {
      if (pending.current?.draft.id === id) {
        window.clearTimeout(pending.current.timer);
        pending.current = null;
      }
      if (lastFailed?.id === id) setFailed(null);
      if (openDraft?.id === id) show(null);
    },
  };
}
