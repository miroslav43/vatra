// „Verifică un mesaj” (ca ui/check/CheckMessageScreen.kt + sensors/share/CheckResultScreen.kt): textul
// lipit (clipboardul se citește doar la „Lipește”), apoi `POST /companion/check` sau, cu setarea pornită,
// doar regulile de pe telefon. Fără rețea, verificarea cade pe aceleași reguli. Textul nu se salvează,
// nu se loghează și nu ajunge la familie; „Cere părerea” trimite doar semnalul.

import * as Clipboard from 'expo-clipboard';
import { useEffect, useRef, useState } from 'react';
import { Linking, StyleSheet, Text, TextInput, View } from 'react-native';

import { messageOf, statusOf } from '../../api/client';
import type { CheckResult } from '../../api/model';
import { checkMessage } from '../../api/vatra';
import { enqueueHelp, subscribeHelpQueue } from '../../helpQueue';
import { checkOnDevice, RulesUnavailableError } from '../../ondevice/analyzer';
import { opinionRequestId } from '../../opinionIds';
import { phoneFor, telUrl } from '../../storage/phones';
import type { QueuedHelp } from '../../storage/queueStore';
import type { Session } from '../../storage/session';
import { checkOnDeviceOnly } from '../../storage/settings';
import { genitive, patternLabels } from '../../texts';
import { Button, Card, Group, Message, Row, Screen } from '../../ui/components';
import { colors, elderText, radius, space } from '../../ui/theme';

const MAX_TEXT = 5000;
const CLIPBOARD_EMPTY = 'Nu e niciun text copiat. Ține apăsat pe mesaj și alege „Copiază”.';
const RULES_UNAVAILABLE = 'Regulile de pe telefon nu pot fi încărcate. Încearcă din nou cu internet.';
const OFFLINE_BADGE = 'Verificare fără internet: am verificat doar pe telefon, mai simplu decât de obicei.';

type Origin = 'server' | 'phone' | 'fallback';

interface Done {
  readonly result: CheckResult;
  readonly origin: Origin;
  readonly text: string;
}

interface Props {
  readonly session: Session;
  readonly onBack: () => void;
  readonly onSignedOut: () => void;
}

function opinionStatus(item: QueuedHelp | undefined, who: string): { text: string; failed: boolean } | null {
  if (!item) return null;
  if (item.status === 'PENDING') return { text: `Am pregătit cererea pentru ${who}. Pleacă imediat ce e internet.`, failed: false };
  if (item.status === 'SENT') return { text: `Cererea a plecat spre ${who}.`, failed: false };
  return { text: item.failure ?? 'Cererea nu a putut pleca. Sună pe cineva cunoscut.', failed: true };
}

export function CheckScreen({ session, onBack, onSignedOut }: Props) {
  const [text, setText] = useState('');
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [onDevice, setOnDevice] = useState(false);
  const [done, setDone] = useState<Done | null>(null);
  const [opinionId, setOpinionId] = useState<string | null>(null);
  const [opinion, setOpinion] = useState<QueuedHelp | undefined>(undefined);
  const mounted = useRef(true);

  const firstHelper = session.helpers[0] ?? null;

  useEffect(() => {
    mounted.current = true;
    checkOnDeviceOnly().then((value) => {
      if (mounted.current) setOnDevice(value);
    });
    return () => {
      mounted.current = false;
    };
  }, []);

  useEffect(() => {
    if (!opinionId) return undefined;
    return subscribeHelpQueue((items) => {
      if (mounted.current) setOpinion(items.find((item) => item.requestId === opinionId));
    });
  }, [opinionId]);

  async function paste() {
    setError('');
    try {
      const copied = await Clipboard.getStringAsync();
      if (!copied.trim()) setNotice(CLIPBOARD_EMPTY);
      else {
        setText(copied.slice(0, MAX_TEXT));
        setNotice('');
      }
    } catch {
      setNotice(CLIPBOARD_EMPTY);
    }
  }

  function local(value: string, origin: Origin): Done | null {
    try {
      return { result: checkOnDevice(value), origin, text: value };
    } catch (caught) {
      setError(caught instanceof RulesUnavailableError ? RULES_UNAVAILABLE : messageOf(caught));
      return null;
    }
  }

  async function check() {
    const value = text.trim().slice(0, MAX_TEXT);
    if (!value || busy) return;
    setBusy(true);
    setError('');
    setNotice('');
    try {
      // Citită din nou la fiecare verificare: alegerea poate fi schimbată din Setări între timp.
      const phoneOnly = await checkOnDeviceOnly();
      let next: Done | null;
      if (phoneOnly) {
        next = local(value, 'phone');
      } else {
        try {
          next = { result: await checkMessage(session.token, value), origin: 'server', text: value };
        } catch (caught) {
          const status = statusOf(caught);
          if (status === 401) {
            onSignedOut();
            return;
          }
          // Fără rețea: aceleași reguli, pe telefon. O eroare 4xx/5xx se arată (nu lipsește serverul).
          if (status === 0) next = local(value, 'fallback');
          else {
            setError(messageOf(caught));
            next = null;
          }
        }
      }
      if (mounted.current && next) setDone(next);
    } finally {
      if (mounted.current) setBusy(false);
    }
  }

  async function callSomeone() {
    const phone = await phoneFor(firstHelper?.id ?? null);
    if (!phone) {
      setError(`Scrie întâi numărul ${genitive(firstHelper?.name ?? '')} în Setări › Oamenii tăi de sprijin.`);
      return;
    }
    try {
      await Linking.openURL(telUrl(phone));
    } catch {
      setError('Telefonul nu poate deschide formarea numărului.');
    }
  }

  async function askOpinion() {
    if (!done || (opinion && opinion.status !== 'FAILED')) return;
    setError('');
    try {
      const requestId = await opinionRequestId(session.memberId, done.text);
      setOpinionId(requestId);
      await enqueueHelp('HELP_REQUEST', 'ASKED_FOR_OPINION', requestId);
    } catch {
      if (mounted.current) setError('Nu am putut pregăti cererea. Sună pe cineva cunoscut.');
    }
  }

  function startOver() {
    setDone(null);
    setText('');
    setOpinionId(null);
    setOpinion(undefined);
    setError('');
  }

  if (done) {
    const { result, origin } = done;
    const high = result.risk === 'high';
    const labels = patternLabels(result.patterns);
    const who = firstHelper?.name ?? 'familie';
    const status = opinionStatus(opinion, who);
    return (
      <Screen title="Verifică un mesaj" backLabel="Acasă" onBack={onBack}>
        {origin === 'fallback' ? <Message kind="info" textValue={OFFLINE_BADGE} /> : null}
        {origin === 'phone' ? <Text style={elderText.meta}>Verificat pe telefon</Text> : null}
        {result.risk === 'none' ? (
          <>
            <View style={[styles.verdict, styles.verdictSafe]} accessibilityRole="header">
              <Text style={[styles.verdictMark, { color: colors.safe }]}>✓</Text>
              <Text style={[elderText.title, styles.verdictText, { color: colors.safe }]}>Nu am observat nimic suspect</Text>
            </View>
            {result.detail ? <Text style={elderText.body}>{result.detail}</Text> : null}
            <Button label="Bine" big onPress={onBack} />
            <Group>
              <Row label="Verifică alt mesaj" onPress={startOver} last />
            </Group>
          </>
        ) : (
          <>
            <View style={[styles.verdict, high ? styles.verdictHigh : styles.verdictMedium]} accessibilityRole="header">
              <Text style={[styles.verdictMark, { color: high ? colors.danger : colors.attention }]}>!</Text>
              <Text style={[elderText.title, styles.verdictText, { color: high ? colors.danger : colors.attention }]}>
                {result.headline || 'Ai grijă cu acest mesaj.'}
              </Text>
            </View>
            {labels.length > 0 ? (
              <Card>
                <Text style={elderText.headline}>Ce am observat</Text>
                {labels.map((label) => (
                  <Text key={label} style={elderText.body}>• {label}</Text>
                ))}
              </Card>
            ) : null}
            {result.detail ? <Text style={elderText.body}>{result.detail}</Text> : null}
            <Button label="Sun pe cineva cunoscut" big onPress={() => void callSomeone()} />
            {firstHelper ? (
              <Button
                label={`Cere părerea ${genitive(firstHelper.name)}`}
                kind="secondary"
                big
                disabled={!!opinion && opinion.status !== 'FAILED'}
                onPress={() => void askOpinion()}
              />
            ) : null}
            {status ? <Message kind={status.failed ? 'error' : 'ok'} textValue={status.text} /> : null}
            <Message kind="error" textValue={error} />
            <Group>
              <Row label="Sar peste" onPress={onBack} last />
            </Group>
          </>
        )}
      </Screen>
    );
  }

  return (
    <Screen title="Verifică un mesaj" backLabel="Acasă" onBack={onBack}>
      <Text style={elderText.body}>Ai primit ceva ciudat? Îți spun dacă pare o înșelătorie.</Text>
      <Card>
        <TextInput
          value={text}
          onChangeText={(value) => {
            setText(value.slice(0, MAX_TEXT));
            setNotice('');
          }}
          multiline
          placeholder="Lipește mesajul aici"
          placeholderTextColor={colors.inkMuted}
          accessibilityLabel="Mesajul de verificat"
          autoCorrect={false}
          style={styles.input}
        />
        <Button label="Lipește" kind="secondary" big onPress={() => void paste()} />
      </Card>
      <Message kind="info" textValue={notice} />
      <Message kind="error" textValue={error} />
      <Button label={busy ? 'Verific…' : 'Verifică'} big disabled={busy || !text.trim()} onPress={() => void check()} />
      <Text style={elderText.meta}>
        Familia nu află ce scrie în mesaj.{onDevice ? ' Verific doar pe telefon (din Setări).' : ''}
      </Text>
    </Screen>
  );
}

const styles = StyleSheet.create({
  input: {
    minHeight: 160,
    borderRadius: radius,
    borderWidth: 1,
    borderColor: colors.separator,
    padding: space.m,
    fontSize: 22,
    lineHeight: 30,
    color: colors.ink,
    textAlignVertical: 'top',
  },
  verdict: { borderRadius: radius + 12, paddingVertical: 28, paddingHorizontal: space.xl, alignItems: 'center', gap: space.m },
  verdictSafe: { backgroundColor: colors.safeContainer },
  verdictHigh: { backgroundColor: colors.dangerContainer },
  verdictMedium: { backgroundColor: colors.attentionContainer },
  verdictMark: { fontSize: 48, lineHeight: 56, fontWeight: '700' },
  verdictText: { textAlign: 'center' },
});
