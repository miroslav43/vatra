// „Ajutor acum” (ca ui/elder/HelpNowScreen.kt): contactele de încredere apar IMEDIAT, fără să aștepte
// serverul, iar cererea HELP_NOW intră în coada locală, cu un `request_id` stabil, și pleacă o singură dată.
// Starea se vede separat: în așteptare, trimisă, primită, preluată, închisă. „Trimite SMS” deschide Mesaje
// cu un text gata scris; bunica apasă singură „Trimite”. Fără „send”, ecranul doar arată pe cine poate suna.

import * as SMS from 'expo-sms';
import { useEffect, useRef, useState } from 'react';
import { Linking, StyleSheet, Text, View } from 'react-native';

import { messageOf, statusOf } from '../../api/client';
import type { Incident } from '../../api/model';
import { closeIncident, getIncident } from '../../api/vatra';
import { enqueueHelp, subscribeHelpQueue } from '../../helpQueue';
import { usePoller } from '../../poller';
import { loadPhones, telUrl } from '../../storage/phones';
import type { Phones } from '../../storage/phones';
import type { QueuedHelp } from '../../storage/queueStore';
import type { Session } from '../../storage/session';
import { genitive } from '../../texts';
import { Button, Card, Message, Screen } from '../../ui/components';
import { colors, elderText, space } from '../../ui/theme';

const POLL_MS = 5000;
const EMERGENCY_NUMBER = '112';
const SMS_TEXT = 'Am nevoie de ajutor. Te rog sună-mă cât poți de repede.';
const NO_DIALER = 'Telefonul nu poate deschide formarea numărului.';
const QUEUE_FAILED = 'Nu am putut pregăti cererea. Sună direct pe cineva de mai sus.';

type Stage = 'PENDING' | 'SENT' | 'RECEIVED' | 'ACCEPTED' | 'CLOSED' | 'FAILED';

const STAGE_LABELS: Readonly<Record<Stage, string>> = {
  PENDING: 'În așteptare',
  SENT: 'Trimisă',
  RECEIVED: 'Primită',
  ACCEPTED: 'Preluată',
  CLOSED: 'Închisă',
  FAILED: 'Netrimisă',
};
const PROGRESS: readonly Stage[] = ['PENDING', 'SENT', 'RECEIVED', 'ACCEPTED', 'CLOSED'];

/** Etapa curentă, din coada locală și din `GET /incidents/{id}` (ca HelpStatus.kt). */
function stageOf(queued: QueuedHelp | undefined, incident: Incident | null): Stage {
  if (queued?.status === 'FAILED') return 'FAILED';
  if (!queued || queued.status === 'PENDING') return 'PENDING';
  if (incident?.state === 'CLOSED') return 'CLOSED';
  if (incident?.state === 'ACCEPTED') return 'ACCEPTED';
  if (incident?.deliveryStatus === 'DELIVERED' || incident?.deliveryStatus === 'ACKNOWLEDGED') return 'RECEIVED';
  if (incident?.deliveryStatus === 'FAILED') return 'FAILED';
  return 'SENT';
}

function stageExplanation(stage: Stage, helperName: string | null): string {
  const helper = helperName ?? 'Omul tău de sprijin';
  switch (stage) {
    case 'PENDING': return 'Cererea e pe telefon. Pleacă singură imediat ce ai internet.';
    case 'SENT': return 'Cererea a plecat. Așteptăm să o vadă cineva.';
    case 'RECEIVED': return `${helper} a primit cererea.`;
    case 'ACCEPTED': return `${helper} a preluat cererea și te sună.`;
    case 'CLOSED': return 'Cererea s-a încheiat.';
    default: return 'Nu am putut trimite cererea. Sună direct pe cineva de mai sus.';
  }
}

interface Props {
  readonly session: Session;
  /** Ales o singură dată, la apăsarea butonului; rămâne același și după „Scrie numărul”, deci nu se dublează. */
  readonly requestId: string;
  readonly send: boolean;
  readonly onSend: () => void;
  readonly onBack: () => void;
  readonly onPhones: () => void;
  readonly onSignedOut: () => void;
}

export function HelpNowScreen({ session, requestId, send, onSend, onBack, onPhones, onSignedOut }: Props) {
  const [phones, setPhones] = useState<Phones | null>(null);
  const [queued, setQueued] = useState<QueuedHelp | undefined>(undefined);
  const [incident, setIncident] = useState<Incident | null>(null);
  const [connectionProblem, setConnectionProblem] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [closing, setClosing] = useState(false);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    loadPhones().then((saved) => {
      if (mounted.current) setPhones(saved);
    });
    const unsubscribe = subscribeHelpQueue((items) => {
      if (mounted.current) setQueued(items.find((item) => item.requestId === requestId));
    });
    return () => {
      mounted.current = false;
      unsubscribe();
    };
  }, [requestId]);

  // Același request_id pus de mai multe ori rămâne o singură cerere (în coadă și pe server).
  useEffect(() => {
    if (!send) return;
    enqueueHelp('HELP_NOW', null, requestId).catch(() => {
      if (mounted.current) setError(QUEUE_FAILED);
    });
  }, [send, requestId]);

  const incidentId = queued?.incidentId ?? null;
  usePoller(async () => {
    if (!incidentId) return;
    try {
      const next = await getIncident(session.token, incidentId);
      if (!mounted.current) return;
      setIncident(next);
      setConnectionProblem(false);
    } catch (caught) {
      if (!mounted.current) return;
      if (statusOf(caught) === 401) onSignedOut();
      else setConnectionProblem(true);
    }
  }, POLL_MS, incidentId !== null && incident?.state !== 'CLOSED');

  async function dial(phone: string) {
    try {
      await Linking.openURL(telUrl(phone));
    } catch {
      setError(NO_DIALER);
    }
  }

  const contacts = session.helpers.map((person) => ({ person, phone: phones?.[person.id] ?? null }));
  const smsNumbers = contacts.map((contact) => contact.phone).filter((phone): phone is string => !!phone);

  async function sendSms() {
    setNotice('');
    try {
      if (!(await SMS.isAvailableAsync())) {
        setError('Telefonul acesta nu poate trimite SMS de aici.');
        return;
      }
      const { result } = await SMS.sendSMSAsync(smsNumbers, SMS_TEXT);
      if (!mounted.current) return;
      if (result === 'sent') setNotice('Mesajul a plecat.');
      else if (result === 'cancelled') setNotice('Nu ai trimis mesajul.');
    } catch {
      if (mounted.current) setError('Nu am putut deschide Mesaje. Sună direct pe cineva.');
    }
  }

  async function closeRequest() {
    if (!incident || closing) return;
    setClosing(true);
    try {
      const state = await closeIncident(session.token, incident.incidentId);
      if (mounted.current) setIncident({ ...incident, state });
    } catch (caught) {
      if (statusOf(caught) === 401) onSignedOut();
      else if (mounted.current) setError(messageOf(caught));
    } finally {
      if (mounted.current) setClosing(false);
    }
  }

  const stage = stageOf(queued, incident);
  const helperName = incident?.helperName ?? null;
  const reached = PROGRESS.indexOf(stage);
  const failure = stage === 'FAILED' ? queued?.failure ?? stageExplanation(stage, helperName) : '';

  return (
    <Screen title={send ? 'Sună pe cineva acum' : 'Sună pe cineva'} backLabel="Acasă" onBack={onBack}>
      {phones === null ? <Text style={elderText.meta}>Se încarcă…</Text> : null}
      {phones !== null && contacts.length === 0 ? (
        <Text style={elderText.body}>
          Nu ai încă oameni de sprijin în Vatra. Dacă e o urgență, sună la {EMERGENCY_NUMBER}.
        </Text>
      ) : null}
      {phones !== null
        ? contacts.map(({ person, phone }) => (phone ? (
          <Button key={person.id} label={`Sună pe ${person.name}`} kind="safe" big onPress={() => void dial(phone)} />
        ) : (
          <Button key={person.id} label={`Scrie numărul ${genitive(person.name)}`} kind="secondary" big onPress={onPhones} />
        )))
        : null}
      <Button label={`Sună la ${EMERGENCY_NUMBER}`} kind="secondary" big onPress={() => void dial(EMERGENCY_NUMBER)} />
      {smsNumbers.length > 0 ? (
        <Button label="Trimite SMS familiei" kind="secondary" big onPress={() => void sendSms()} />
      ) : null}
      <Message textValue={notice} kind="ok" />
      <Message textValue={error} kind="error" />

      {!send ? (
        <Card>
          <Text style={elderText.headline}>Vrei să anunți și familia?</Text>
          <Text style={elderText.body}>Află doar că ai nevoie de ajutor.</Text>
          <Button label="Trimite cererea de ajutor" kind="danger" big onPress={onSend} />
        </Card>
      ) : null}

      {send && stage === 'FAILED' ? <Message kind="error" textValue={failure} /> : null}
      {send && stage !== 'FAILED' ? (
        <Card>
          <Text style={elderText.headline}>Cererea ta: {STAGE_LABELS[stage]}</Text>
          <Text style={elderText.body}>{stageExplanation(stage, helperName)}</Text>
          {PROGRESS.map((step, index) => (
            <View key={step} style={styles.step} accessible accessibilityLabel={`${STAGE_LABELS[step]}: ${index <= reached ? 'făcut' : 'urmează'}`}>
              <Text style={[styles.mark, index <= reached ? styles.done : styles.todo]}>{index <= reached ? '✓' : '○'}</Text>
              <Text style={[elderText.body, index === reached && styles.current]}>{STAGE_LABELS[step]}</Text>
            </View>
          ))}
          {connectionProblem && stage !== 'PENDING' ? (
            <Text style={elderText.meta}>Nu am legătură cu serverul acum. Încerc din nou.</Text>
          ) : null}
        </Card>
      ) : null}
      {send && incident && incident.state !== 'CLOSED' ? (
        <Button
          label={closing ? 'Se închide…' : 'Sunt bine, închide cererea'}
          kind="secondary"
          big
          disabled={closing}
          onPress={() => void closeRequest()}
        />
      ) : null}
      {send ? (
        <Text style={elderText.meta}>Cererea pleacă singură când e internet, cât Vatra e deschisă.</Text>
      ) : null}
    </Screen>
  );
}

const styles = StyleSheet.create({
  step: { flexDirection: 'row', alignItems: 'center', gap: space.m },
  mark: { fontSize: 22, width: 28, textAlign: 'center' },
  done: { color: colors.safe },
  todo: { color: colors.inkMuted },
  current: { fontWeight: '700' },
});
