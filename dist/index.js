import { registerPlugin } from '@capacitor/core';
const BarcodeReceiver = registerPlugin('BarcodeReceiver');
// Автоматически включаем debug-логи и подписываемся на их вывод в консоль.
try {
    // Включаем логи (на случай, если на стороне нативного плагина они отключены)
    // Безопасно: игнорируем ошибку, если метод не доступен в рантайме.
    // В Android сейчас включено по умолчанию, но оставим включение здесь как дубль.
    // eslint-disable-next-line @typescript-eslint/no-floating-promises
    BarcodeReceiver.enableDebugLogging({ enabled: true });
}
catch (e) {
    // noop
}
try {
    // eslint-disable-next-line @typescript-eslint/no-floating-promises
    BarcodeReceiver.addListener('barcodeLog', (log) => {
        const level = (log === null || log === void 0 ? void 0 : log.level) || 'debug';
        const prefix = '[BarcodeReceiver]';
        if (level === 'error') {
            // eslint-disable-next-line no-console
            console.error(prefix, log);
        }
        else if (level === 'warn') {
            // eslint-disable-next-line no-console
            console.warn(prefix, log);
        }
        else {
            // eslint-disable-next-line no-console
            console.log(prefix, log);
        }
    });
}
catch (e) {
    // noop
}
export default BarcodeReceiver;
