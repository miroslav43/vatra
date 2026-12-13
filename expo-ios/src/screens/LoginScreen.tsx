// Intrarea cu codul de invitație (`POST /invites/{code}/accept`), ca pe pagina web (login.js).
// Codul trăiește doar în câmp cât se scrie; nu se salvează și nu se loghează.

import { useState } from 'react';
import { StyleSheet, Text, TextInput, View } from 'react-native';

import { BAD_RESPONSE, messageOf, statusOf } from '../api/client';
import type { AcceptResult } from '../api/model';
import { acceptInvite, logoutDevice } from '../api/vatra';
import { Button, Card, Message, Screen } from '../ui/components';
import { HearthCard } from '../ui/Hearth';
import { colors, MIN_TOUCH, radius, space, text } from '../ui/theme';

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
      {/* Prima impresie, ca pe Android: focul viu, cu urarea peste el. */}
      <HearthCard state="attention" title="Bine ai venit în Vatra" detail="Te ajută când cineva încearcă să te păcălească." height={240} />
      <Text style={text.body}>
        Intră cu codul de invitație primit de la familie: omul de sprijin vede cererile de ajutor, iar bunica are
        „Ajutor acum”, verificarea mesajelor și jurnalul.
      </Text>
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
});
