// Numerele de telefon, salvate DOAR pe acest telefon (ca PhoneNumbersStep.kt pe Android): pentru omul de
// sprijin, ale celor pe care îi sprijină; pentru bunică, ale oamenilor ei de sprijin. Se scriu de mână sau se
// aleg din agendă. Un câmp gol înseamnă „fără număr”; „Mai târziu” iese fără să salveze nimic.

import { presentContactPickerAsync } from 'expo-contacts/legacy';
import { useEffect, useRef, useState } from 'react';
import { StyleSheet, Text, TextInput } from 'react-native';

import { statusOf } from '../api/client';
import type { Person } from '../api/model';
import { getFamily } from '../api/vatra';
import { loadPhones, savePhones, validPhone } from '../storage/phones';
import { saveLinks } from '../storage/session';
import type { Session } from '../storage/session';
import { genitive } from '../texts';
import { Button, Card, Group, Message, Row, Screen } from '../ui/components';
import { colors, elderText, MIN_TOUCH, radius, space, text } from '../ui/theme';

const OFFLINE = 'Nu am putut citi familia de pe server; arăt lista de la intrare.';
const SAVE_FAILED = 'Telefonul nu a putut salva numerele. Încearcă din nou.';
const NO_NUMBER = 'Contactul ales nu are număr de telefon.';
const PICKER_FAILED = 'Nu am putut deschide agenda. Scrie numărul de mână.';

export type PhoneGroup = 'supported' | 'helpers';

interface Props {
  readonly session: Session;
  readonly group: PhoneGroup;
  readonly backLabel: string;
  readonly onSessionChange: (session: Session) => void;
  readonly onBack: () => void;
  readonly onSignedOut: () => void;
}

const COPY: Readonly<Record<PhoneGroup, { title: string; explanation: string; empty: string }>> = {
  supported: {
    title: 'Numere de telefon',
    explanation: 'Numerele rămân doar pe acest telefon. Nu le trimitem nicăieri. Cu ele, pe ecranul unei cereri '
      + 'apare butonul „Sună”.',
    empty: 'Nu sprijini pe nimeni acum. Când cineva te alege om de sprijin, apare aici.',
  },
  helpers: {
    title: 'Oamenii tăi de sprijin',
    explanation: 'Numerele rămân doar pe acest telefon. Nu le trimitem nicăieri. Cu ele, la „Ajutor acum” îi suni '
      + 'cu o singură apăsare.',
    empty: 'Nu ai încă oameni de sprijin în Vatra. Îi alegi din Setări › Cine te ajută.',
  },
};

/** Primul număr al contactului ales, cum e scris în agendă. */
function firstNumber(contact: Awaited<ReturnType<typeof presentContactPickerAsync>>): string | null {
  const numbers = contact?.phoneNumbers ?? [];
  const chosen = numbers.find((phone) => phone.isPrimary) ?? numbers[0];
  return chosen?.number?.trim() || chosen?.digits?.trim() || null;
}

export function PhonesScreen({ session, group, backLabel, onSessionChange, onBack, onSignedOut }: Props) {
  const elder = group === 'helpers';
  const copy = COPY[group];
  const [people, setPeople] = useState<readonly Person[]>(elder ? session.helpers : session.supported);
  const [values, setValues] = useState<Record<string, string>>({});
  const [saved, setSaved] = useState<Record<string, string>>({});
  const [error, setError] = useState('');
  const [info, setInfo] = useState('');
  const [saving, setSaving] = useState(false);
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    loadPhones().then((phones) => {
      if (!mounted.current) return;
      setSaved({ ...phones });
      setValues((typed) => ({ ...phones, ...typed }));
    });
    getFamily(session.token)
      .then(async (links) => {
        if (!mounted.current) return;
        setPeople(elder ? links.helpers : links.supported);
        onSessionChange(await saveLinks(session, links));
      })
      .catch((caught: unknown) => {
        if (!mounted.current) return;
        if (statusOf(caught) === 401) onSignedOut();
        else setInfo(OFFLINE);
      });
    return () => {
      mounted.current = false;
    };
    // O singură citire la deschiderea ecranului.
  }, []);

  function setValue(personId: string, value: string) {
    setValues((current) => ({ ...current, [personId]: value }));
    if (error) setError('');
  }

  /** Agenda iOS: fereastra sistemului dă doar contactul ales, fără acces la toată agenda. */
  async function pick(person: Person) {
    try {
      const contact = await presentContactPickerAsync();
      if (!contact || !mounted.current) return;
      const number = firstNumber(contact);
      if (number) setValue(person.id, number);
      else setError(NO_NUMBER);
    } catch {
      if (mounted.current) setError(PICKER_FAILED);
    }
  }

  async function save() {
    if (saving) return;
    const next: Record<string, string> = { ...saved };
    for (const person of people) {
      const typed = (values[person.id] ?? '').trim();
      if (!typed) {
        delete next[person.id];
        continue;
      }
      const phone = validPhone(typed);
      if (!phone) {
        setError(`Numărul ${genitive(person.name)} nu pare corect. Scrie-l doar cu cifre, de exemplu 0722 123 456.`);
        return;
      }
      next[person.id] = phone;
    }
    setSaving(true);
    try {
      await savePhones(next);
      onBack();
    } catch {
      if (mounted.current) setError(SAVE_FAILED);
    } finally {
      if (mounted.current) setSaving(false);
    }
  }

  const bodyStyle = elder ? elderText.body : text.body;
  const nameStyle = elder ? elderText.headline : text.headline;

  return (
    <Screen title={copy.title} backLabel={backLabel} onBack={onBack}>
      <Text style={bodyStyle}>{copy.explanation}</Text>
      <Message textValue={info} kind="info" />
      {people.length === 0 ? (
        <Card>
          <Text style={bodyStyle}>{copy.empty}</Text>
        </Card>
      ) : (
        people.map((person) => (
          <Card key={person.id}>
            <Text style={nameStyle}>{person.name}</Text>
            <TextInput
              value={values[person.id] ?? ''}
              onChangeText={(value) => setValue(person.id, value)}
              keyboardType="phone-pad"
              textContentType="telephoneNumber"
              autoComplete="tel"
              placeholder="0722 123 456"
              placeholderTextColor={colors.inkMuted}
              accessibilityLabel={`Numărul ${genitive(person.name)}`}
              style={[styles.input, elder && styles.inputBig]}
            />
            <Button label="Alege din agendă" kind="secondary" big={elder} onPress={() => void pick(person)} />
          </Card>
        ))
      )}
      <Message textValue={error} kind="error" />
      {people.length > 0 ? (
        <Button label={saving ? 'Se salvează…' : 'Salvează'} onPress={() => void save()} disabled={saving} big={elder} />
      ) : null}
      <Group>
        <Row label="Mai târziu" onPress={onBack} disabled={saving} last />
      </Group>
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
    fontSize: 20,
    color: colors.ink,
    backgroundColor: colors.surface,
  },
  inputBig: { minHeight: 64, fontSize: 24 },
});
