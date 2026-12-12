// O cerere (`GET /incidents/{id}`, la 5 s cât aplicația e în prim-plan), ca backend/app/web/request.js:
// situația, urgența, starea, „Preiau cererea” și „E în siguranță”. „Sună” apare doar dacă numărul celui
// care a cerut e salvat pe acest telefon.

import { useEffect, useRef, useState } from 'react';
import { Linking, Text } from 'react-native';

import { messageOf, statusOf } from '../api/client';
import type { Incident, IncidentState } from '../api/model';
import { acceptIncident, closeIncident, getIncident } from '../api/vatra';
import { usePoller } from '../poller';
import { phoneFor, telUrl } from '../storage/phones';
import type { Session } from '../storage/session';
import { callNow, genitive, incidentHeadline, stateLine, urgencyText } from '../texts';
import { Button, Card, Message, Screen } from '../ui/components';
import { colors, text } from '../ui/theme';

const POLL_MS = 5000;
const PRIVACY_NOTE = 'Vatra nu trimite conversația sau mesajul, doar situația.';
const NO_DIALER = 'Telefonul nu poate deschide formarea numărului.';

interface Props {
  readonly session: Session;
  readonly incidentId: string;
  readonly onBack: () => void;
  readonly onSignedOut: () => void;
}

type Action = (token: string, incidentId: string) => Promise<IncidentState>;

export function RequestScreen({ session, incidentId, onBack, onSignedOut }: Props) {
  const [incident, setIncident] = useState<Incident | null>(null);
  const [loadError, setLoadError] = useState('');
  const [actionError, setActionError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [polling, setPolling] = useState(true);
  const [phone, setPhone] = useState<string | null>(null);
  const busyRef = useRef(false);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  async function refresh() {
    try {
      const next = await getIncident(session.token, incidentId);
      if (!mounted.current) return;
      setIncident(next);
      setLoadError('');
      if (next.state === 'CLOSED') setPolling(false);
    } catch (error) {
      if (!mounted.current) return;
      const status = statusOf(error);
      if (status === 401) {
        onSignedOut();
        return;
      }
      setLoadError(messageOf(error));
      if (status === 403 || status === 404) setPolling(false);
    }
  }

  const poller = usePoller(refresh, POLL_MS, polling);

  const subjectId = incident?.subjectId ?? null;
  useEffect(() => {
    let current = true;
    phoneFor(subjectId).then((value) => {
      if (current) setPhone(value);
    });
    return () => {
      current = false;
    };
  }, [subjectId]);

  async function run(action: Action, doneText: string) {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    setActionError('');
    setNotice('');
    try {
      const state = await action(session.token, incidentId);
      if (!mounted.current) return;
      setIncident((previous) => (previous ? { ...previous, state } : previous));
      setNotice(doneText);
      poller.refresh();
    } catch (error) {
      if (!mounted.current) return;
      if (statusOf(error) === 401) onSignedOut();
      else setActionError(messageOf(error));
    } finally {
      busyRef.current = false;
      if (mounted.current) setBusy(false);
    }
  }

  async function call(number: string) {
    try {
      await Linking.openURL(telUrl(number));
    } catch {
      setActionError(NO_DIALER);
    }
  }

  return (
    <Screen title="Cererea" backLabel="Cereri" onBack={onBack}>
      <Message textValue={loadError} kind="error" />
      {incident === null ? (
        loadError ? null : <Text style={text.meta}>Se încarcă cererea…</Text>
      ) : (
        <>
          <Card tone={incident.state === 'CLOSED' ? 'closed' : 'urgent'}>
            <Text style={text.title}>{incidentHeadline(incident)}</Text>
            {incident.state !== 'CLOSED' && urgencyText(incident.urgency) ? (
              <Text style={[text.headline, { color: incident.urgency === 'high' ? colors.danger : colors.attention }]}>
                {urgencyText(incident.urgency)}
              </Text>
            ) : null}
            <Text style={text.body}>{stateLine(incident, session.name)}</Text>
            <Text style={text.meta}>{PRIVACY_NOTE}</Text>
          </Card>
          <Message textValue={notice} kind="ok" />
          <Message textValue={actionError} kind="error" />
          {incident.state === 'CLOSED' ? (
            <>
              {/* Imediat după „E în siguranță”, confirmarea e deja în `notice`. */}
              {notice ? null : <Text style={text.body}>Cererea e închisă.</Text>}
              <Button label="Înapoi la cereri" kind="secondary" onPress={onBack} />
            </>
          ) : (
            <>
              {incident.state === 'HELP_REQUESTED' ? (
                <Button
                  label={busy ? 'Se trimite…' : 'Preiau cererea'}
                  disabled={busy}
                  onPress={() => run(acceptIncident, 'Ai preluat cererea.')}
                />
              ) : null}
              {phone ? (
                <Button label={callNow(incident.subjectName)} kind="secondary" onPress={() => call(phone)} />
              ) : (
                <Text style={text.meta}>
                  Ca să poți suna de aici, adaugă numărul {genitive(incident.subjectName)} în „Numere de telefon”, pe
                  ecranul cu cereri.
                </Text>
              )}
              <Button
                label="E în siguranță"
                kind="safe"
                disabled={busy}
                onPress={() => run(closeIncident, 'Gata: cererea e închisă.')}
              />
            </>
          )}
        </>
      )}
    </Screen>
  );
}
