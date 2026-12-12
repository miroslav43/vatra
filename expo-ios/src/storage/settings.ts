// Setarea „Verific mesajele doar pe telefon” (implicit oprită, ca demo-ul cu AI să rămână la fel). E o alegere
// a telefonului, nu a contului, și nu pleacă la server. Dacă nu poate fi citită, se presupune „pornită”:
// mai bine o verificare mai simplă decât un text trimis împotriva alegerii omului (ca OnDeviceSetting.kt).

import AsyncStorage from '@react-native-async-storage/async-storage';

const ON_DEVICE_KEY = 'vatra.checkOnDevice';

export async function checkOnDeviceOnly(): Promise<boolean> {
  try {
    return (await AsyncStorage.getItem(ON_DEVICE_KEY)) === '1';
  } catch {
    return true;
  }
}

export async function setCheckOnDeviceOnly(enabled: boolean): Promise<void> {
  await AsyncStorage.setItem(ON_DEVICE_KEY, enabled ? '1' : '0');
}
