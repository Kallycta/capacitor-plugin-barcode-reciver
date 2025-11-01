import { registerPlugin } from '@capacitor/core';

export interface BarcodeReceiverPlugin {
  startListening(): Promise<{ success: boolean; message?: string }>;
  stopListening(): Promise<{ success: boolean; message?: string }>;
  addListener(
    eventName: 'onBarcodeScanned',
    listenerFunc: (data: { barcode: string; timestamp: number; action?: string; type?: string }) => void
  ): Promise<{ remove: () => void }>;
}

const BarcodeReceiver = registerPlugin<BarcodeReceiverPlugin>('BarcodeReceiver');

export default BarcodeReceiver;