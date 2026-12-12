// Jurnalul de transparență (`GET /me/journal`, ca ui/journal/JournalEntryCard.kt): ce semnal a plecat despre
// mine, către cine, când și cu ce câmpuri (doar numele lor), „Trimis” sau „Respins” cu motivul.

import { useEffect, useRef, useState } from 'react';
import { Text } from 'react-native';

import { messageOf, statusOf } from '../../api/client';
import type { JournalEntry } from '../../api/model';
import { getJournal } from '../../api/vatra';
import type { Session } from '../../storage/session';
import {
  formatLocalTime, mainFieldLabels, rejectionReasonText, signalTypeLabel, technicalFieldLabels,
} from '../../texts';
import { Button, Card, Message, Screen } from '../../ui/components';
import { colors, elderText } from '../../ui/theme';

interface Props {
  readonly session: Session;
  readonly onBack: () => void;
  readonly onSignedOut: () => void;
}

function EntryCard({ entry }: { readonly entry: JournalEntry }) {
  const main = mainFieldLabels(entry.fields);
  const technical = [
    technicalFieldLabels(entry.fields).join(', '),
    entry.grantVersion !== null ? `După acordul tău, versiunea ${entry.grantVersion}` : '',
  ].filter(Boolean);
  return (
    <Card>
      <Text style={elderText.headline}>{signalTypeLabel(entry.signalType)}</Text>
      <Text style={elderText.meta}>
        Către {entry.recipientName ?? 'nimeni'} · {formatLocalTime(entry.createdAt)}
      </Text>
      <Text style={[elderText.body, { color: entry.sent ? colors.safe : colors.danger, fontWeight: '600' }]}>
        {entry.sent ? 'Trimis' : 'Respins'}
      </Text>
      {!entry.sent ? <Text style={elderText.body}>Motivul: {rejectionReasonText(entry.reason)}</Text> : null}
      {main.length > 0 ? (
        <Text style={elderText.body}>{entry.sent ? 'A aflat' : 'Ar fi aflat'}: {main.join(', ')}</Text>
      ) : null}
      {technical.length > 0 ? <Text style={elderText.meta}>Date tehnice: {technical.join('\n')}</Text> : null}
    </Card>
  );
}

export function JournalScreen({ session, onBack, onSignedOut }: Props) {
  const [entries, setEntries] = useState<readonly JournalEntry[] | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const mounted = useRef(true);

  async function load() {
    if (busy) return;
    setBusy(true);
    try {
      const next = await getJournal(session.token);
      if (!mounted.current) return;
      setEntries(next);
      setError('');
    } catch (caught) {
      if (!mounted.current) return;
      if (statusOf(caught) === 401) onSignedOut();
      else setError(messageOf(caught));
    } finally {
      if (mounted.current) setBusy(false);
    }
  }

  useEffect(() => {
    mounted.current = true;
    void load();
    return () => {
      mounted.current = false;
    };
    // O citire la deschidere; „Reîmprospătează” citește din nou.
  }, []);

  return (
    <Screen title="Jurnal" backLabel="Acasă" onBack={onBack}>
      <Text style={elderText.body}>Tot ce a plecat despre tine, către cine și când. Niciodată conținut.</Text>
      <Message kind="error" textValue={error} />
      {entries === null && !error ? <Text style={elderText.meta}>Se încarcă jurnalul…</Text> : null}
      {entries !== null && entries.length === 0 ? (
        <Card>
          <Text style={elderText.body}>Încă nu a plecat niciun semnal despre tine.</Text>
        </Card>
      ) : null}
      {(entries ?? []).map((entry) => (
        <EntryCard key={entry.id} entry={entry} />
      ))}
      <Button label={busy ? 'Se încarcă…' : 'Reîmprospătează'} kind="secondary" big disabled={busy} onPress={() => void load()} />
    </Screen>
  );
}
