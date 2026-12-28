import { useEffect, useState } from 'react';

export interface Device {
  serial: string;
  state: string;
  model?: string | null;
}

/** Which device the next runs use. Kept in the browser, and ignored while that device is not online. */
export function useDevice() {
  const [devices, setDevices] = useState<Device[]>([]);
  const [chosen, setChosen] = useState(() => localStorage.getItem('device') ?? '');

  // Asks again when the window comes back, because phones are plugged in at any time.
  useEffect(() => {
    let cancelled = false;
    const load = () => fetch('/api/devices')
      .then((response) => (response.ok ? response.json() : []))
      .then((list: Device[]) => { if (!cancelled) setDevices(list.filter((d) => d.state === 'device')); })
      .catch((error) => console.error('Error loading devices:', error));
    void load();
    window.addEventListener('focus', load);
    return () => {
      cancelled = true;
      window.removeEventListener('focus', load);
    };
  }, []);

  const choose = (serial: string) => {
    localStorage.setItem('device', serial);
    setChosen(serial);
  };

  return { devices, serial: devices.find((d) => d.serial === chosen)?.serial, choose };
}
