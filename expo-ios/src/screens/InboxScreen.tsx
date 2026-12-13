// Lista din `GET /inbox` (ca backend/app/web/inbox.js): cererile de ajutor, propunerile „ar vrea să
// vorbiți”, rezumatele săptămânale și starea scutului. Fără conținut. Ecranul nu se stinge cât e deschis.

import { useKeepAwake } from 'expo-keep-awake';
import { Text } from 'react-native';

import type { InboxItem } from '../api/model';
import type { Session } from '../storage/session';
import {
  allGoodText, formatLocalTime, helpHeadline, incidentStateText, proposalHeadline, shieldText, statusSentence,
  STATUS_CALM_DETAIL, urgencyText,
} from '../texts';
import { Button, Card, Group, Message, Row, Screen, SectionTitle } from '../ui/components';
import { HearthCard } from '../ui/Hearth';
import { colors, text } from '../ui/theme';

const FAMILY_KINDS: ReadonlySet<string> = new Set(['PROPOSAL', 'ALL_GOOD']);

interface Props {
  readonly session: Session;
  readonly items: readonly InboxItem[] | null;
  readonly error: string;
  readonly notificationsAllowed: boolean | null;
  readonly pendingTalk: ReadonlySet<string>;
  readonly loggingOut: boolean;
  readonly onOpen: (incidentId: string) => void;
  readonly onTalked: (signalId: string) => void;
  readonly onPhones: () => void;
  readonly onLogout: () => void;
}

function RequestCard({ item, onOpen }: { readonly item: InboxItem; readonly onOpen: (id: string) => void }) {
  const closed = item.state === 'CLOSED';
  const details = [urgencyText(item.urgency), formatLocalTime(item.createdAt), incidentStateText(item.state)]
    .filter(Boolean)
    .join(' · ');
  const incidentId = item.incidentId;
  return (
    <Card tone={closed ? 'closed' : item.urgency === 'high' ? 'urgent' : 'plain'}>
      <Text style={text.headline}>{helpHeadline(item.subjectName, item.kind, item.situation)}</Text>
      <Text style={text.meta}>{details}</Text>
      {incidentId ? (
        // O cerere închisă nu mai cere atenție: butonul ei e liniștit.
        <Button label="Deschide cererea" kind={closed ? 'secondary' : 'primary'} onPress={() => onOpen(incidentId)} />
      ) : null}
    </Card>
  );
}

function ProposalCard({ item, pending, onTalked }: {
  readonly item: InboxItem;
  readonly pending: boolean;
  readonly onTalked: (signalId: string) => void;
}) {
  const signalId = item.signalId;
  return (
    <Card>
      <Text style={text.headline}>{proposalHeadline(item.subjectName)}</Text>
      <Text style={text.meta}>{formatLocalTime(item.createdAt)}</Text>
      <Text style={text.body}>Sună când poți, apoi apasă „Am vorbit”.</Text>
      {signalId ? (
        <Button label={pending ? 'Se trimite…' : 'Am vorbit'} disabled={pending} onPress={() => onTalked(signalId)} />
      ) : null}
    </Card>
  );
}

function InfoCard({ title, meta }: { readonly title: string; readonly meta: string }) {
  return (
    <Card>
      <Text style={text.body}>{title}</Text>
      <Text style={text.meta}>{meta}</Text>
    </Card>
  );
}

export function InboxScreen(props: Props) {
  const { session, items, error, notificationsAllowed, pendingTalk, loggingOut } = props;
  useKeepAwake();

  const all = items ?? [];
  const requests = all.filter((item) => item.kind !== 'SHIELD_STATUS' && !FAMILY_KINDS.has(item.kind));
  const proposals = all.filter((item) => item.kind === 'PROPOSAL');
  const summaries = all.filter((item) => item.kind === 'ALL_GOOD');
  const shields = all.filter((item) => item.kind === 'SHIELD_STATUS');
  const subtitle = [session.name, session.family].filter(Boolean).join(' · ');
  // Propoziția de stare, ca pe web: doar cererile deschise contează.
  const open = requests.filter((item) => item.state !== 'CLOSED');
  const urgent = open.some((item) => item.urgency === 'high');
  const first = open[0];
  const detail = first
    ? `${helpHeadline(first.subjectName, first.kind, first.situation)} · ${formatLocalTime(first.createdAt)}`
    : STATUS_CALM_DETAIL;

  return (
    <Screen title="Cereri" subtitle={subtitle}>
      {items !== null ? (
        // Ca pe Android și pe web: focul spune starea (jar = liniște, flacără = cerere, mare și roșu = urgent).
        <HearthCard state={urgent ? 'urgent' : open.length > 0 ? 'attention' : 'calm'} title={statusSentence(open)} detail={detail} />
      ) : null}
      <Message textValue={error} kind="error" />
      {notificationsAllowed === false ? (
        <Message
          kind="info"
          textValue="Notificările sunt oprite pentru Expo Go. Cererile noi apar tot aici, cu vibrație. Le poți porni din Setări › Expo Go › Notificări."
        />
      ) : null}

      {items === null && !error ? <Text style={text.meta}>Se încarcă cererile…</Text> : null}

      {items !== null && requests.length === 0 && proposals.length === 0 ? (
        <Card>
          <Text style={text.headline}>Nicio cerere acum.</Text>
          <Text style={text.body}>
            Cererile noi apar aici singure cât aplicația e deschisă, cu o notificare și o vibrație.
          </Text>
        </Card>
      ) : null}

      {proposals.map((item) => (
        <ProposalCard
          key={item.signalId ?? item.createdAt}
          item={item}
          pending={item.signalId !== null && pendingTalk.has(item.signalId)}
          onTalked={props.onTalked}
        />
      ))}
      {requests.map((item) => (
        <RequestCard key={item.incidentId ?? item.createdAt} item={item} onOpen={props.onOpen} />
      ))}

      {summaries.length > 0 ? <SectionTitle>Rezumate săptămânale</SectionTitle> : null}
      {summaries.map((item) => (
        <InfoCard key={item.signalId ?? item.createdAt} title={allGoodText(item)} meta={formatLocalTime(item.createdAt)} />
      ))}

      {shields.length > 0 ? <SectionTitle>Protecții</SectionTitle> : null}
      {shields.map((item) => (
        <InfoCard
          key={`${item.subjectName}-${item.createdAt}`}
          title={shieldText(item.subjectName, item.active)}
          meta={formatLocalTime(item.createdAt)}
        />
      ))}

      <Group>
        <Row label="Numere de telefon" chevron onPress={props.onPhones} />
        <Row label={loggingOut ? 'Se iese…' : 'Ieși'} destructive disabled={loggingOut} onPress={props.onLogout} last />
      </Group>
      <Text style={text.meta}>
        Lista se reîmprospătează la 5 secunde cât aplicația e deschisă. Cu aplicația în fundal nu vine nimic.
      </Text>
    </Screen>
  );
}
