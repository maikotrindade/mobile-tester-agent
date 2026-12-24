import { useCallback, useEffect, useState } from 'react';

export interface Model {
  id: string;
  name: string;
  supportsTemperature: boolean;
  supportsCompression: boolean;
}

export interface Provider {
  id: string;
  name: string;
  keyEnv: string | null;
  keySource: 'settings' | 'env' | null;
  models: Model[];
}

export interface Catalog {
  providers: Provider[];
  /** Ids from older versions, mapped to `provider:model`. */
  aliases: Record<string, string>;
}

/** The models and key status the backend reports. `catalog` stays null until it answers. */
export function useModels() {
  const [catalog, setCatalog] = useState<Catalog | null>(null);
  const [failed, setFailed] = useState(false);

  const reload = useCallback(async () => {
    try {
      const response = await fetch('/api/models');
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      setCatalog(await response.json());
      setFailed(false);
    } catch (error) {
      console.error('Error loading models:', error);
      setFailed(true);
    }
  }, []);

  // eslint-disable-next-line react-hooks/set-state-in-effect -- state is set after the request, not during the effect
  useEffect(() => { void reload(); }, [reload]);

  return { catalog, failed, reload };
}
