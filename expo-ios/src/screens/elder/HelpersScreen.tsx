// „Cine te ajută” (ca ui/family/HelpersEditor.kt + HelperCard.kt): bunica își alege SINGURĂ oamenii de sprijin
// din familie (principiul 5), ordinea = cine e anunțat primul, și salvează cu `PUT /me/helpers`. Pentru fiecare
// om salvat: „Trimite automat la risc mare” (acordul, `POST`/`PUT /me/consents`), rezumatul săptămânal (doar
// numere) și numărul de telefon, ținut doar pe acest telefon.

import { useEffect, useRef, useState } from 'react';
import { Alert, Pressable, StyleSheet, Switch, Text, View } from 'react-native';

import { messageOf, statusOf } from '../../api/client';
import type { Consent, Member, Person } from '../../api/model';
import { createConsent, getConsents, getFamily, putHelpers, updateConsent } from '../../api/vatra';
import { loadPhones } from '../../storage/phones';
import type { Phones } from '../../storage/phones';
import { saveLinks } from '../../storage/session';
import type { Session } from '../../storage/session';
import { genitive } from '../../texts';
import { Button, Card, Message, Screen, SectionTitle } from '../../ui/components';
import { colors, elderText, MIN_TOUCH, radius, space } from '../../ui/theme';

const MAX_HELPERS = 5;
const ORDER = ['Anunțat primul', 'Anunțat al doilea', 'Anunțat al treilea', 'Anunțat al patrulea', 'Anunțat al cincilea'];
const INTRO = '„Ajutor acum” îi anunță pe toți deodată. O cerere de ajutor ajunge întâi la primul din listă; dacă nu '
  + 'răspunde, la următorul.';

interface Props {
  readonly session: Session;
  readonly onSessionChange: (session: Session) => void;
  readonly onBack: () => void;
  readonly onPhones: () => void;
  readonly onSignedOut: () => void;
}

/** Acordul activ (nerevocat, neexpirat) de acest tip către acest om, dacă există. */
function activeGrant(consents: readonly Consent[], helperId: string, type: string): Consent | null {
  const now = Date.now();
  const active = consents.filter((consent) => consent.recipientId === helperId && consent.signalType === type
    && consent.revokedAt === null && (consent.expiresAt === null || Date.parse(consent.expiresAt) > now));
  return active[active.length - 1] ?? null;
}

function withConsent(consents: readonly Consent[], updated: Consent): Consent[] {
  return consents.some((consent) => consent.id === updated.id)
    ? consents.map((consent) => (consent.id === updated.id ? updated : consent))
    : [...consents, updated];
}

function moved<T>(list: readonly T[], index: number, delta: number): T[] {
  const target = index + delta;
  if (target < 0 || target >= list.length) return [...list];
  const next = [...list];
  const [item] = next.splice(index, 1);
  if (item !== undefined) next.splice(target, 0, item);
  return next;
}

/** „Andrei”, „Andrei și Ioana”, „Andrei, Ioana și Mihai”. */
function joinNames(names: readonly string[]): string {
  if (names.length <= 1) return names[0] ?? '';
  return `${names.slice(0, -1).join(', ')} și ${names[names.length - 1]}`;
}

function consentText(name: string, grant: Consent | null): string {
  if (!grant) return 'Acum nu-i pleacă nicio cerere de ajutor, doar „Ajutor acum”.';
  if (grant.autoSend) return `Dacă Vatra vede un pericol mare, îi cere singură ajutorul ${genitive(name)}.`;
  return 'Cererea de ajutor pleacă doar când o trimiți tu.';
}

function SmallButton({ label, a11y, onPress, disabled, danger = false }: {
  readonly label: string;
  readonly a11y?: string;
  readonly onPress: () => void;
  readonly disabled?: boolean;
  readonly danger?: boolean;
}) {
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityLabel={a11y ?? label}
      accessibilityState={{ disabled: !!disabled }}
      style={({ pressed }) => [styles.small, pressed && styles.pressed, disabled && styles.disabled]}
    >
      <Text style={[styles.smallText, danger && { color: colors.danger }]}>{label}</Text>
    </Pressable>
  );
}

function SwitchLine({ title, detail, value, disabled, onChange }: {
  readonly title: string;
  readonly detail: string;
  readonly value: boolean;
  readonly disabled: boolean;
  readonly onChange: (value: boolean) => void;
}) {
  return (
    <View style={styles.switchBlock}>
      <View style={styles.switchRow}>
        <Text style={[elderText.headline, styles.flex]}>{title}</Text>
        <Switch
          value={value}
          disabled={disabled}
          onValueChange={onChange}
          trackColor={{ true: colors.safe, false: colors.separator }}
          accessibilityLabel={title}
        />
      </View>
      <Text style={elderText.meta}>{detail}</Text>
    </View>
  );
}

export function HelpersScreen({ session, onSessionChange, onBack, onPhones, onSignedOut }: Props) {
  const [members, setMembers] = useState<readonly Member[] | null>(null);
  const [saved, setSaved] = useState<readonly Person[]>(session.helpers);
  const [chosen, setChosen] = useState<readonly Person[]>(session.helpers);
  const [consents, setConsents] = useState<readonly Consent[]>([]);
  const [phones, setPhones] = useState<Phones>({});
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [saving, setSaving] = useState(false);
  const [busyFor, setBusyFor] = useState<string | null>(null);
  const mounted = useRef(true);
  const sessionRef = useRef(session);
  sessionRef.current = session;

  function failed(caught: unknown) {
    if (!mounted.current) return;
    if (statusOf(caught) === 401) onSignedOut();
    else setError(messageOf(caught));
  }

  useEffect(() => {
    mounted.current = true;
    loadPhones().then((saved) => mounted.current && setPhones(saved));
    getFamily(session.token)
      .then(async (links) => {
        if (!mounted.current) return;
        setMembers(links.members);
        setSaved(links.helpers);
        setChosen(links.helpers);
        onSessionChange(await saveLinks(sessionRef.current, links));
      })
      .catch(failed);
    getConsents(session.token).then((list) => mounted.current && setConsents(list)).catch(failed);
    return () => {
      mounted.current = false;
    };
    // O citire la deschidere.
  }, []);

  async function save() {
    setSaving(true);
    setError('');
    setNotice('');
    try {
      const helpers = await putHelpers(session.token, chosen.map((person) => person.id));
      if (!mounted.current) return;
      setSaved(helpers);
      setChosen(helpers);
      setNotice(helpers.length === 0 ? 'Am salvat. Nu ai ales pe nimeni.' : 'Am salvat.');
      onSessionChange(await saveLinks(sessionRef.current, {
        members: members ?? [], helpers, supported: sessionRef.current.supported,
      }));
      // Cine a ieșit din listă și-a pierdut acordurile: le citim din nou.
      const fresh = await getConsents(session.token);
      if (mounted.current) setConsents(fresh);
    } catch (caught) {
      failed(caught);
    } finally {
      if (mounted.current) setSaving(false);
    }
  }

  function confirmSave() {
    const removed = saved.filter((old) => !chosen.some((person) => person.id === old.id));
    if (removed.length === 0) {
      void save();
      return;
    }
    const verb = removed.length === 1 ? 'nu mai primește' : 'nu mai primesc';
    Alert.alert(
      'Scoți din listă?',
      `${joinNames(removed.map((person) => person.name))} ${verb} cererile tale de ajutor și nici „Ajutor acum”.`,
      [
        { text: 'Renunț', style: 'cancel' },
        { text: 'Da, salvează', style: 'destructive', onPress: () => void save() },
      ],
    );
  }

  /** „Trimite automat la risc mare”: fără acord → acord nou; cu acord → doar `auto_send`. */
  async function changeAutoSend(person: Person, autoSend: boolean) {
    setBusyFor(person.id);
    setError('');
    try {
      const grant = activeGrant(consents, person.id, 'HELP_REQUEST');
      const updated = grant
        ? await updateConsent(session.token, grant.id, { autoSend })
        : await createConsent(session.token, person.id, 'HELP_REQUEST', autoSend);
      if (mounted.current) setConsents((list) => withConsent(list, updated));
    } catch (caught) {
      failed(caught);
    } finally {
      if (mounted.current) setBusyFor(null);
    }
  }

  /** Rezumatul săptămânal: pornit → acord ALL_GOOD (pleacă singur); oprit → revocarea acordului. */
  async function changeSummary(person: Person, on: boolean) {
    setBusyFor(person.id);
    setError('');
    try {
      const grant = activeGrant(consents, person.id, 'ALL_GOOD');
      let updated: Consent | null = null;
      if (on && !grant) updated = await createConsent(session.token, person.id, 'ALL_GOOD', true);
      if (!on && grant) updated = await updateConsent(session.token, grant.id, { revoked: true });
      if (updated && mounted.current) setConsents((list) => withConsent(list, updated));
    } catch (caught) {
      failed(caught);
    } finally {
      if (mounted.current) setBusyFor(null);
    }
  }

  const dirty = chosen.map((person) => person.id).join('|') !== saved.map((person) => person.id).join('|');
  const candidates = (members ?? []).filter((member) => member.id !== session.memberId && member.hasPhone
    && !chosen.some((person) => person.id === member.id));

  return (
    <Screen title="Cine te ajută" backLabel="Setări" onBack={onBack}>
      <Text style={elderText.body}>{INTRO}</Text>
      <Message kind="error" textValue={error} />
      <Message kind="ok" textValue={notice} />
      {members === null && !error ? <Text style={elderText.meta}>Se încarcă familia…</Text> : null}

      {members !== null && chosen.length === 0 ? (
        <Card>
          <Text style={elderText.headline}>Încă nu ai ales pe nimeni</Text>
          <Text style={elderText.body}>Alege pe cine să anunțăm când ai nevoie de ajutor.</Text>
        </Card>
      ) : null}

      {chosen.map((person, index) => {
        const isSaved = saved.some((old) => old.id === person.id);
        const grant = activeGrant(consents, person.id, 'HELP_REQUEST');
        const summary = activeGrant(consents, person.id, 'ALL_GOOD');
        const busy = saving || busyFor === person.id;
        const phone = phones[person.id];
        return (
          <Card key={person.id}>
            <View style={styles.headerRow}>
              <View style={styles.flex}>
                <Text style={elderText.headline}>{person.name}</Text>
                <Text style={elderText.meta}>{ORDER[index] ?? ORDER[ORDER.length - 1]}</Text>
              </View>
              {chosen.length > 1 ? (
                <View style={styles.moves}>
                  <SmallButton label="▲" a11y={`Mută mai sus: ${person.name}`} disabled={busy || index === 0} onPress={() => { setChosen(moved(chosen, index, -1)); setNotice(''); }} />
                  <SmallButton label="▼" a11y={`Mută mai jos: ${person.name}`} disabled={busy || index === chosen.length - 1} onPress={() => { setChosen(moved(chosen, index, 1)); setNotice(''); }} />
                </View>
              ) : null}
            </View>
            {isSaved ? (
              <>
                <SwitchLine
                  title="Trimite automat la risc mare"
                  detail={consentText(person.name, grant)}
                  value={grant?.autoSend === true}
                  disabled={busy}
                  onChange={(value) => void changeAutoSend(person, value)}
                />
                {!grant ? (
                  <Button
                    label="Permite cererile, doar când le trimit eu"
                    kind="secondary"
                    disabled={busy}
                    onPress={() => void changeAutoSend(person, false)}
                  />
                ) : null}
                <SwitchLine
                  title="Trimite-i un rezumat săptămânal"
                  detail="Doar numere: câte mesaje ai verificat, câte avertizări și câte cereri de ajutor. Fără mesaje, fără nume, fără ore."
                  value={summary !== null}
                  disabled={busy}
                  onChange={(value) => void changeSummary(person, value)}
                />
                <Button
                  label={phone ? `Numărul: ${phone}` : `Scrie numărul ${genitive(person.name)}`}
                  kind="secondary"
                  disabled={busy || dirty}
                  onPress={onPhones}
                />
              </>
            ) : (
              <Text style={elderText.meta}>Nou în listă. Apasă „Salvează” mai jos.</Text>
            )}
            <SmallButton
              label="Scoate din listă"
              danger
              disabled={busy}
              onPress={() => { setChosen(chosen.filter((other) => other.id !== person.id)); setNotice(''); }}
            />
          </Card>
        );
      })}

      {members !== null && members.length <= 1 ? (
        <Text style={elderText.meta}>Deocamdată ești singură în familie. Când intră și alții, îi poți alege aici.</Text>
      ) : null}
      {members !== null && chosen.length >= MAX_HELPERS ? (
        <Text style={elderText.meta}>Poți alege cel mult {MAX_HELPERS} oameni de sprijin.</Text>
      ) : null}
      {members !== null && chosen.length < MAX_HELPERS && candidates.length > 0 ? (
        <>
          <SectionTitle>Adaugă din familie</SectionTitle>
          {candidates.map((member) => (
            <Button
              key={member.id}
              label={`＋ ${member.name}`}
              kind="secondary"
              big
              disabled={saving}
              onPress={() => {
                setChosen([...chosen, { id: member.id, name: member.name }]);
                setNotice('');
              }}
            />
          ))}
        </>
      ) : null}

      {dirty ? (
        <Button label={saving ? 'Salvez…' : 'Salvează'} big disabled={saving} onPress={confirmSave} />
      ) : null}
      {dirty ? <Text style={elderText.meta}>Numerele de telefon le poți scrie după ce salvezi.</Text> : null}
    </Screen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  headerRow: { flexDirection: 'row', alignItems: 'center', gap: space.m },
  moves: { flexDirection: 'row', gap: space.s },
  small: {
    minHeight: MIN_TOUCH,
    minWidth: MIN_TOUCH,
    paddingHorizontal: space.m,
    borderRadius: radius,
    backgroundColor: colors.neutralButton,
    alignItems: 'center',
    justifyContent: 'center',
  },
  smallText: { fontSize: 20, fontWeight: '600', color: colors.accent },
  switchBlock: { gap: space.xs, paddingVertical: space.s },
  switchRow: { flexDirection: 'row', alignItems: 'center', gap: space.m, minHeight: 56 },
  pressed: { opacity: 0.75 },
  disabled: { opacity: 0.4 },
});
