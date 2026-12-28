import ui from '../ui.module.css';
import { useLanguage } from '../i18n/useLanguage';
import type { useDevice } from './useDevice';

/** Shown only when there is a choice to make. */
export function DeviceField({ devices, serial, choose }: ReturnType<typeof useDevice>) {
  const { t } = useLanguage();
  if (devices.length < 2) return null;
  return (
    <div className={ui.field}>
      <label htmlFor="device" className={ui.label}>{t('device.label')}</label>
      <select
        id="device"
        className={ui.input}
        value={serial ?? ''}
        aria-describedby="device-help"
        onChange={(e) => choose(e.target.value)}
      >
        <option value="">{t('device.auto')}</option>
        {devices.map((d) => <option key={d.serial} value={d.serial}>{d.model ? `${d.model} (${d.serial})` : d.serial}</option>)}
      </select>
      <p id="device-help" className={ui.help}>{t('device.help')}</p>
    </div>
  );
}
