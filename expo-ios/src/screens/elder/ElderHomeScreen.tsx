// Ecranul bunicii (ca ui/elder/ElderHomeContent.kt, în stilul Assistive Access): focul cu salutul, butonul roșu
// „Ajutor acum” și patru plăci mari. Pe iPhone nu există ascultarea apelului, deci titlul nu spune
// „Ești protejată”: spune doar ce e adevărat.

import { Ionicons } from '@expo/vector-icons';
import type { ComponentProps } from 'react';
import { useEffect, useState } from 'react';
import { Pressable, StyleSheet, Text, useWindowDimensions, View } from 'react-native';

import { subscribeHelpQueue } from '../../helpQueue';
import type { Session } from '../../storage/session';
import { Button, Card, Message, Screen } from '../../ui/components';
import { HearthCard } from '../../ui/Hearth';
import { colors, ELDER_TOUCH, elderText, radius, space, tiles as tileColors } from '../../ui/theme';

/** Peste mărimea asta a textului din iOS, plăcile trec una sub alta, ca să nu se taie cuvintele. */
const ONE_COLUMN_FONT_SCALE = 1.3;

interface Props {
  readonly session: Session;
  readonly onHelpNow: () => void;
  readonly onCheck: () => void;
  readonly onCall: () => void;
  readonly onJournal: () => void;
  readonly onSettings: () => void;
  readonly onHelpers: () => void;
}

interface Tile {
  readonly label: string;
  readonly icon: ComponentProps<typeof Ionicons>['name'];
  readonly color: string;
  readonly onPress: () => void;
}

function TileCard({ tile }: { readonly tile: Tile }) {
  return (
    <Pressable
      onPress={tile.onPress}
      accessibilityRole="button"
      accessibilityLabel={tile.label}
      style={({ pressed }) => [styles.tile, pressed && styles.pressed]}
    >
      <View style={[styles.icon, { backgroundColor: tile.color }]} importantForAccessibility="no">
        <Ionicons name={tile.icon} size={36} color={colors.surface} />
      </View>
      <Text style={[elderText.headline, styles.tileLabel]}>{tile.label}</Text>
    </Pressable>
  );
}

export function ElderHomeScreen({ session, onHelpNow, onCheck, onCall, onJournal, onSettings, onHelpers }: Props) {
  const { fontScale } = useWindowDimensions();
  const [waiting, setWaiting] = useState(false);

  useEffect(() => subscribeHelpQueue((items) => setWaiting(items.some((item) => item.status === 'PENDING'))), []);

  const tiles: Tile[] = [
    { label: 'Verifică un mesaj', icon: 'chatbubble-ellipses', color: tileColors.blue, onPress: onCheck },
    { label: 'Sună pe cineva', icon: 'call', color: tileColors.green, onPress: onCall },
    { label: 'Jurnalul', icon: 'list', color: tileColors.orange, onPress: onJournal },
    { label: 'Setări', icon: 'settings-sharp', color: tileColors.gray, onPress: onSettings },
  ];
  const columns = fontScale > ONE_COLUMN_FONT_SCALE ? 1 : 2;
  const rows: Tile[][] = [];
  for (let i = 0; i < tiles.length; i += columns) rows.push(tiles.slice(i, i + columns));

  return (
    <Screen>
      {/* Ca pe Android (Assistive Access): focul nemișcat, cu salutul peste el. */}
      <HearthCard state="calm" title={`Bună, ${session.name}`} height={170} still big />
      <Pressable
        onPress={onHelpNow}
        accessibilityRole="button"
        accessibilityLabel="Ajutor acum"
        accessibilityHint="Îți arată pe cine poți suna și anunță familia."
        style={({ pressed }) => [styles.helpNow, pressed && styles.pressed]}
      >
        <Text style={styles.helpNowText}>Ajutor acum</Text>
      </Pressable>
      {waiting ? (
        <Message
          kind="info"
          textValue="O cerere de ajutor așteaptă internetul. Pleacă singură când revine, cât Vatra e deschisă."
        />
      ) : null}
      {session.helpers.length === 0 ? (
        <Card>
          <Text style={elderText.headline}>Cine te ajută?</Text>
          <Text style={elderText.body}>Alege pe cineva, ca cererea de ajutor să aibă cui să plece.</Text>
          <Button label="Alege oamenii" big onPress={onHelpers} />
        </Card>
      ) : null}
      {rows.map((row) => (
        <View key={row.map((tile) => tile.label).join('|')} style={styles.row}>
          {row.map((tile) => (
            <TileCard key={tile.label} tile={tile} />
          ))}
        </View>
      ))}
    </Screen>
  );
}

const styles = StyleSheet.create({
  helpNow: {
    minHeight: ELDER_TOUCH + 40,
    borderRadius: radius + 8,
    backgroundColor: colors.dangerElder,
    alignItems: 'center',
    justifyContent: 'center',
    paddingVertical: space.l,
    paddingHorizontal: space.l,
  },
  helpNowText: { fontSize: 34, lineHeight: 41, fontWeight: '700', color: colors.surface, textAlign: 'center' },
  row: { flexDirection: 'row', gap: space.m },
  tile: {
    flex: 1,
    minHeight: 150,
    backgroundColor: colors.surface,
    borderRadius: radius + 4,
    padding: space.l,
    alignItems: 'center',
    justifyContent: 'center',
    gap: space.m,
  },
  icon: { width: 64, height: 64, borderRadius: 16, alignItems: 'center', justifyContent: 'center' },
  tileLabel: { textAlign: 'center' },
  pressed: { opacity: 0.75 },
});
