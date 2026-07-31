import { registerPlugin } from '@capacitor/core';

export interface BarcodeReceiverPlugin {
  startListening(): Promise<{ success: boolean; message?: string }>;
  stopListening(): Promise<{ success: boolean; message?: string }>;
  enableDebugLogging(options: { enabled: boolean }): Promise<{ success: boolean; enabled: boolean }>;
  getRecentLogs(options?: { clear?: boolean }): Promise<{ logs: Array<{ level: 'debug' | 'info' | 'warn' | 'error'; message: string; context?: string; timestamp: number; extras?: Record<string, unknown> }> }>;
  restartReceiver(): Promise<{ success: boolean; message?: string }>;
  softResetScanner(options?: { package?: string; className?: string; ordered?: boolean; flags?: number; permission?: string }): Promise<{ success: boolean; message?: string }>;
  enableScannerUniversal(options?: { package?: string; className?: string; ordered?: boolean; flags?: number; permission?: string }): Promise<{ success: boolean; message?: string }>;
  sendBroadcastIntent(options: { action: string; extras?: Record<string, unknown>; categories?: string[]; package?: string; className?: string; ordered?: boolean; flags?: number; permission?: string }): Promise<{ success: boolean; message?: string }>;
  debugQueryReceivers(options: { action: string; package?: string; className?: string }): Promise<{ receivers: Array<{ packageName?: string; receiverName?: string; permission?: string; exported?: boolean; priority?: number; filterActions?: string[] }>; count: number }>;
  configureReceiverActions(options: { actions?: string[]; categories?: string[]; priority?: number }): Promise<{ success: boolean; actionsCount: number; categoriesCount: number; priority: number }>;
  configureInterception(options: { blockActions?: string[]; abortOrdered?: boolean; priority?: number }): Promise<{ success: boolean; blockedCount: number; priority: number; abortOrdered: boolean }>;
  setAutoEnableOnClose(options: { enabled: boolean; delayMs?: number; package?: string; className?: string; ordered?: boolean; flags?: number; permission?: string }): Promise<{ success: boolean; enabled: boolean; delayMs: number }>;
  setPassiveMode(options: { passive: boolean }): Promise<{ success: boolean; passive: boolean }>;
  addListener(
      eventName: 'onBarcodeScanned',
      listenerFunc: (data: { barcode: string; timestamp: number; action?: string; type?: string }) => void
  ): Promise<{ remove: () => void }>;
  addListener(
      eventName: 'barcodeLog',
      listenerFunc: (log: { level: 'debug' | 'info' | 'warn' | 'error'; message: string; context?: string; timestamp: number }) => void
  ): Promise<{ remove: () => void }>;
}

const BarcodeReceiver = registerPlugin<BarcodeReceiverPlugin>('BarcodeReceiver');

// Автоматически включаем debug-логи и подписываемся на их вывод в консоль.
try {
  // Включаем логи (на случай, если на стороне нативного плагина они отключены)
  // Безопасно: игнорируем ошибку, если метод не доступен в рантайме.
  // В Android сейчас включено по умолчанию, но оставим включение здесь как дубль.
  // eslint-disable-next-line @typescript-eslint/no-floating-promises
  BarcodeReceiver.enableDebugLogging({ enabled: true });
} catch (e) {
  // noop
}

try {
  // eslint-disable-next-line @typescript-eslint/no-floating-promises
  BarcodeReceiver.addListener('barcodeLog', (log) => {
    const level = (log?.level as 'debug' | 'info' | 'warn' | 'error') || 'debug';
    const prefix = '[BarcodeReceiver]';
    if (level === 'error') {
      // eslint-disable-next-line no-console
      console.error(prefix, log);
    } else if (level === 'warn') {
      // eslint-disable-next-line no-console
      console.warn(prefix, log);
    } else {
      // eslint-disable-next-line no-console
      console.log(prefix, log);
    }
  });
} catch (e) {
  // noop
}

export default BarcodeReceiver;