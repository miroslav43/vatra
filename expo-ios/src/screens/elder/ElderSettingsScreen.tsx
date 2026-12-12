// Setările bunicii: cine o ajută, numerele lor, „Verific mesajele doar pe telefon” și „Ieși”.

import { useEffect, useState } from 'react';
import { StyleSheet, Switch, Text, View } from 'react-native';

import type { Session } from '../../storage/session';
import { checkOnDeviceOnly, setCheckOnDeviceOnly } from '../../storage/settings';
import { Card, Group, Message, Row, Screen } from '../../ui/components';
import { colors, elderText, space } from '../../ui/theme';

interface Props {
  readonly session: Session;
  readonly loggingOut: boolean;
  readonly onBack: () => void;
  readonly onHelpers: () => void;
  readonly onPhones: () => void;
  readonly onLogout: () => void;
}

export function ElderSettingsScreen({ session, loggingOut, onBack, onHelpers, onPhones, onLogout }: Props) {
  const [onDevice, setOnDevice] = useState<boolean | null>(null);
  const [error, setError] = useState('');

  useEffect(() => {
    checkOnDeviceOnly().then(setOnDevice);
  }, []);

  async function toggle(value: boolean) {
    setOnDevice(value);
    try {
      await setCheckOnDeviceOnly(value);
      setError('');
    } catch {
      setOnDevice(!value);
      setError('Telefonul nu a putut salva alegerea. Încearcă din nou.');
    }
  }

  const subtitle = [session.name, session.family].filter(Boolean).join(' · ');

  return (
    <Screen title="Setări" subtitle={subtitle} backLabel="Acasă" onBack={onBack}>
      <Group>
        <Row label="Cine te ajută" chevron onPress={onHelpers} />
        <Row label="Numerele oamenilor de sprijin" chevron onPress={onPhones} last />
      </Group>
      <Card>
        <View style={styles.switchRow}>
          <Text style={[elderText.headline, styles.switchLabel]}>Verific mesajele doar pe telefon</Text>
          <Switch
            value={onDevice === true}
            disabled={onDevice === null}
            onValueChange={(value) => void toggle(value)}
            trackColor={{ true: colors.safe, false: colors.separator }}
            accessibilityLabel="Verific mesajele doar pe telefon"
          />
        </View>
        <Text style={elderText.meta}>
          Pornit: textul mesajului nu mai pleacă deloc de pe telefon. Verificarea e mai simplă, fără model și fără
          lista numerelor raportate, deci un mesaj de la un număr raportat poate primi doar „atenție”, nu „risc mare”.
        </Text>
      </Card>
      <Message kind="error" textValue={error} />
      <Group>
        <Row label={loggingOut ? 'Se iese…' : 'Ieși'} destructive disabled={loggingOut} onPress={onLogout} last />
      </Group>
      <Text style={elderText.meta}>
        Pe iPhone, Vatra nu ascultă apelurile și nu primește mesaje partajate. Pentru asta e aplicația de pe Android.
      </Text>
    </Screen>
  );
}

const styles = StyleSheet.create({
  switchRow: { flexDirection: 'row', alignItems: 'center', gap: space.m, minHeight: 56 },
  switchLabel: { flex: 1 },
});
