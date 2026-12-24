import { useEffect, useState } from 'react';
import { useRun } from './useRun';

export interface Persona {
  id: string;
  name: string;
  profile: string;
  goal: string;
}

/** Who the next runs act as. Kept in the browser, and only offered once the backend lists it. */
export function usePersona() {
  const { report } = useRun();
  const unreachable = report.state === 'unreachable';
  const [personas, setPersonas] = useState<Persona[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [id, setId] = useState(() => localStorage.getItem('persona') ?? '');

  // Asks again once a backend that was down answers.
  useEffect(() => {
    if (unreachable) return;
    let cancelled = false;
    fetch('/api/personas')
      .then((response) => {
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        return response.json();
      })
      .then((list) => { if (!cancelled) { setPersonas(list); setFailed(false); } })
      .catch((error) => {
        console.error('Error loading personas:', error);
        if (!cancelled) setFailed(true);
      });
    return () => { cancelled = true; };
  }, [unreachable]);

  const choose = (next: string) => {
    localStorage.setItem('persona', next);
    setId(next);
  };

  return { personas: personas ?? [], persona: personas?.find((p) => p.id === id), failed, choose };
}
