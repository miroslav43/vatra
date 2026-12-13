// Intrarea cu codul de invitație (`POST /invites/{code}/accept`), ca pe pagina web (login.js).
// Codul trăiește doar în câmp cât se scrie; nu se salvează și nu se loghează.

import { Ionicons } from '@expo/vector-icons';
import type { ComponentProps } from 'react';
import { useState } from 'react';
import { StyleSheet, Text, TextInput, View } from 'react-native';

import { BAD_RESPONSE, messageOf, statusOf } from '../api/client';
import type { AcceptResult } from '../api/model';
import { acceptInvite, logoutDevice } from '../api/vatra';
import { Button, Card, Message, Screen } from '../ui/components';
import { HearthCard } from '../ui/Hearth';
import { colors, MIN_TOUCH, radius, space, text, tiles } from '../ui/theme';

/** Cele patru părți ale aplicației, la fel ca pe primul ecran de pe Android (WelcomeStep.kt). */
const FEATURES: ReadonlyArray<{
  readonly title: string;
  readonly detail: string;
  readonly icon: ComponentProps<typeof Ionicons>['name'];
  readonly tint: string;
}> = [
  { title: 'Apeluri și mesaje verificate', detail: 'Îți spune când ceva pare o înșelătorie.', icon: 'shield', tint: colors.accent },
  { title: 'Ajutor acum', detail: 'Un buton cheamă familia, chiar și fără internet.', icon: 'heart', tint: colors.danger },
  { title: 'Copiii, în siguranță online', detail: 'Pe telefon, la televizor și în browser.', icon: 'happy', tint: tiles.indigo },
  { title: 'Familia mai aproape', detail: 'Planuri comune și vești o dată pe săptămână.', icon: 'people', tint: tiles.orange },
];

const CODE_PATTERN = /^[A-Z0-9]{4,32}$/;
const BAD_CODE = 'Codul are doar litere și cifre (între 4 și 32).';
const NO_SUCH_CODE = 'Codul de invitație nu există. Verifică literele și cifrele.';
const CODE_USED = 'Codul a fost deja folosit. Cere unul nou.';
const MINOR_ZONE = 'Zona copilului nu e disponibilă pe iPhone în demo.';
const NOT_A_HELPER = 'Codul acesta nu e nici al unui om de sprijin, nici al unei bunici. Pe iPhone, Vatra are doar aceste '
  + 'două roluri în demo.';

interface Props {
  readonly initialError: string;
  readonly initialInfo: string;
  /** Păstrează sesiunea; întoarce un text dacă n-a reușit, altfel null. */
  readonly onSignedIn: (result: AcceptResult) => Promise<string | null>;
}

/** Mesajul serverului, dacă a trimis unul; altfel textele noastre pentru 404 și 410. */
function inviteMessage(error: unknown): string {
  const message = messageOf(error);
  if (message !== BAD_RESPONSE) return message;
  if (statusOf(error) === 404) return NO_SUCH_CODE;
  if (statusOf(error) === 410) return CODE_USED;
  return message;
}

/** Ca pe web: dispozitivul tocmai creat pentru un cod pe care iPhone-ul nu îl poate folosi se închide la loc. */
function closeDevice(token: string): void {
  logoutDevice(token).catch(() => undefined);
}

export function LoginScreen({ initialError, initialInfo, onSignedIn }: Props) {
  const [code, setCode] = useState('');
  const [error, setError] = useState(initialError);
  const [info, setInfo] = useState(initialInfo);
  const [busy, setBusy] = useState(false);

  async function submit() {
    if (busy) return;
    const normalized = code.trim().toUpperCase();
    setInfo('');
    if (!CODE_PATTERN.test(normalized)) {
      setError(BAD_CODE);
      return;
    }
    setError('');
    setBusy(true);
    try {
      const result = await acceptInvite(normalized);
      if (result.role === 'MINOR') {
        closeDevice(result.token);
        setError(MINOR_ZONE);
        return;
      }
      // Bunica (ELDER) are ecranele ei; restul trebuie să fie adult sau om de sprijin.
      if (result.role !== 'ELDER' && result.role !== 'ADULT' && result.supported.length === 0) {
        closeDevice(result.token);
        setError(NOT_A_HELPER);
        return;
      }
      const problem = await onSignedIn(result);
      if (problem) setError(problem);
      else setCode('');
    } catch (caught) {
      setError(inviteMessage(caught));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Screen>
      {/* Prima impresie, ca pe Android: focul viu, cu urarea peste el; dedesubt, toate cele patru părți ale aplicației. */}
      <HearthCard state="attention" title="Bine ai venit în Vatra" detail="Ține familia în siguranță, de la bunici la copii." height={240} />
      <View>
        <View style={styles.list}>
          {FEATURES.map((feature, i) => (
            <View
              key={feature.title}
              style={[styles.row, i < FEATURES.length - 1 && styles.rowSeparator]}
              accessible
              accessibilityLabel={`${feature.title}. ${feature.detail}`}
            >
              <View style={[styles.tile, { backgroundColor: feature.tint }]}>
                <Ionicons name={feature.icon} size={18} color={colors.surface} />
              </View>
              <View style={styles.rowText}>
                <Text style={text.body}>{feature.title}</Text>
                <Text style={text.meta}>{feature.detail}</Text>
              </View>
            </View>
          ))}
        </View>
        <Text style={[text.meta, styles.privacy]}>Familia vede doar că ai nevoie de ajutor, nu ce vorbești.</Text>
      </View>
      <Text style={text.body}>Intră cu codul de invitație primit de la familie.</Text>
      <Message textValue={info} kind="ok" />
      <Card>
        <Text style={text.headline}>
          Codul de invitație
        </Text>
        <TextInput
          value={code}
          onChangeText={(value) => {
            setCode(value);
            if (error) setError('');
          }}
          onSubmitEditing={submit}
          editable={!busy}
          autoCapitalize="characters"
          autoCorrect={false}
          spellCheck={false}
          autoComplete="off"
          textContentType="none"
          returnKeyType="go"
          maxLength={32}
          placeholder="de exemplu K7M2QXP9RT"
          placeholderTextColor={colors.inkMuted}
          accessibilityLabel="Codul de invitație"
          style={styles.input}
        />
        <View style={styles.gap} />
        <Button label={busy ? 'Se verifică…' : 'Intră'} onPress={submit} disabled={busy} />
      </Card>
      <Message textValue={error} kind="error" />
    </Screen>
  );
}

const styles = StyleSheet.create({
  input: {
    minHeight: MIN_TOUCH + 4,
    borderRadius: radius,
    borderWidth: 1,
    borderColor: colors.separator,
    paddingHorizontal: space.m,
    fontSize: 22,
    letterSpacing: 2,
    color: colors.ink,
    backgroundColor: colors.surface,
  },
  gap: { height: space.xs },
  list: { backgroundColor: colors.surface, borderRadius: radius, overflow: 'hidden' },
  row: { flexDirection: 'row', alignItems: 'center', gap: space.m, paddingVertical: space.s + 2, paddingHorizontal: space.l },
  rowSeparator: { borderBottomWidth: StyleSheet.hairlineWidth, borderBottomColor: colors.separator },
  tile: { width: 30, height: 30, borderRadius: 7, alignItems: 'center', justifyContent: 'center' },
  rowText: { flex: 1, gap: 1 },
  privacy: { fontSize: 13, lineHeight: 18, marginTop: space.s, paddingHorizontal: space.l },
});
