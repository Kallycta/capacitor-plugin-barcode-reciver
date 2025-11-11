export interface BarcodeReceiverPlugin {
    startListening(): Promise<{
        success: boolean;
        message?: string;
    }>;
    stopListening(): Promise<{
        success: boolean;
        message?: string;
    }>;
    addListener(eventName: 'onBarcodeScanned', listenerFunc: (data: {
        barcode: string;
        timestamp: number;
        action?: string;
        type?: string;
    }) => void): Promise<{
        remove: () => void;
    }>;
}
declare const BarcodeReceiver: BarcodeReceiverPlugin;
export default BarcodeReceiver;
