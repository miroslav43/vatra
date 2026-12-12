// Vatra pe iPhone (Expo Go). După rol: omul de sprijin (cererile, o cerere, numerele) sau bunica („Ajutor
// acum”, „Verifică un mesaj”, jurnalul, setările). Navigarea e o simplă stare.
// Omul de sprijin: inbox-ul se citește la 5 s cât aplicația e în prim-plan, pe orice ecran, ca o cerere nouă
// să fie anunțată o singură dată (notificare locală + vibrație). Bunica: coada cererilor de ajutor pornește
// cu sesiunea și trimite când e rețea.

import { randomUUID } from 'expo-crypto';
import { StatusBar } from 'expo-status-bar';
import { useCallback, useEffect, useRef, useState } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { announceNewRequest, ensureNotificationPermission, setupAlerts } from './src/alerts';
import { messageOf, statusOf } from './src/api/client';
import type { AcceptResult, InboxItem } from './src/api/model';
import { confirmTalked, getFamily, getInbox, logoutDevice } from './src/api/vatra';
import { resetHelpQueue, startHelpQueue, stopHelpQueue } from './src/helpQueue';
import { usePoller } from './src/poller';
import { CheckScreen } from './src/screens/elder/CheckScreen';
import { ElderHomeScreen } from './src/screens/elder/ElderHomeScreen';
import { ElderSettingsScreen } from './src/screens/elder/ElderSettingsScreen';
import { HelpersScreen } from './src/screens/elder/HelpersScreen';
import { HelpNowScreen } from './src/screens/elder/HelpNowScreen';
import { JournalScreen } from './src/screens/elder/JournalScreen';
import { InboxScreen } from './src/screens/InboxScreen';
import { LoginScreen } from './src/screens/LoginScreen';
import { PhonesScreen } from './src/screens/PhonesScreen';
import { RequestScreen } from './src/screens/RequestScreen';
import { loadAnnounced, saveAnnounced } from './src/storage/announced';
import { clearAll, loadSession, saveLinks, saveSession } from './src/storage/session';
import type { Session } from './src/storage/session';
import { colors, text } from './src/ui/theme';

setupAlerts();

const POLL_MS = 5000;
const SIGNED_OUT = 'Nu mai ești conectat. Intră din nou cu codul de invitație.';
const LOGGED_OUT = 'Ai ieșit. Aplicația nu mai ține minte intrarea pe acest telefon.';
const LOGOUT_UNCONFIRMED = 'Ai ieșit de pe acest telefon, dar serverul nu a putut fi anunțat. '
  + 'Intrarea acestui telefon poate rămâne activă pe server.';
const SAVE_FAILED = 'Telefonul nu a putut păstra intrarea. Încearcă din nou.';

type HelpNowRoute = { readonly name: 'helpNow'; readonly requestId: string; readonly send: boolean };

type Route =
  // omul de sprijin
  | { readonly name: 'inbox' }
  | { readonly name: 'request'; readonly incidentId: string }
  | { readonly name: 'phones' }
  // bunica
  | { readonly name: 'home' }
  | HelpNowRoute
  | { readonly name: 'check' }
  | { readonly name: 'journal' }
  | { readonly name: 'settings' }
  | { readonly name: 'helpers' }
  | { readonly name: 'helperPhones'; readonly back: HelpNowRoute | { readonly name: 'helpers' } | null };

interface InboxState {
  readonly items: readonly InboxItem[] | null;
  readonly error: string;
}

const EMPTY_INBOX: InboxState = { items: null, error: '' };

const isElder = (session: Session | null) => session?.role === 'ELDER';
const startRoute = (session: Session | null): Route => (isElder(session) ? { name: 'home' } : { name: 'inbox' });

/** O cerere de ajutor pe care încă n-a preluat-o nimeni. */
function isOpenHelp(item: InboxItem): item is InboxItem & { incidentId: string } {
  return (item.kind === 'HELP_NOW' || item.kind === 'HELP_REQUEST') && item.state === 'HELP_REQUESTED'
    && item.incidentId !== null;
}

export default function App() {
  return (
    <SafeAreaProvider>
      <StatusBar style="dark" />
      <Root />
    </SafeAreaProvider>
  );
}

function Root() {
  const [booting, setBooting] = useState(true);
  const [session, setSession] = useState<Session | null>(null);
  const [route, setRoute] = useState<Route>({ name: 'inbox' });
  const [loginMessage, setLoginMessage] = useState({ error: '', info: '' });
  const [inbox, setInbox] = useState<InboxState>(EMPTY_INBOX);
  const [notificationsAllowed, setNotificationsAllowed] = useState<boolean | null>(null);
  const [pendingTalk, setPendingTalk] = useState<ReadonlySet<string>>(new Set());
  const [loggingOut, setLoggingOut] = useState(false);
  const sessionRef = useRef<Session | null>(null);
  const announcedRef = useRef<Set<string> | null>(null);

  const applySession = useCallback((next: Session | null) => {
    sessionRef.current = next;
    setSession(next);
  }, []);

  useEffect(() => {
    loadSession().then((saved) => {
      applySession(saved);
      setRoute(startRoute(saved));
      setBooting(false);
    });
  }, [applySession]);

  const token = session?.token ?? null;
  const elder = isElder(session);

  // Omul de sprijin primește notificări locale; bunica nu are ce primi pe iPhone.
  useEffect(() => {
    if (token && !elder) ensureNotificationPermission().then(setNotificationsAllowed);
  }, [token, elder]);

  /** Șterge tot ce ține de sesiune și arată intrarea, cu un mesaj. */
  const signOut = useCallback(async (errorText: string, infoText = '') => {
    // Întâi uităm tokenul în memorie: o citire încă în curs nu mai scrie nimic după asta.
    sessionRef.current = null;
    announcedRef.current = null;
    resetHelpQueue();
    await clearAll();
    applySession(null);
    setInbox(EMPTY_INBOX);
    setPendingTalk(new Set());
    setRoute({ name: 'inbox' });
    setLoginMessage({ error: errorText, info: infoText });
  }, [applySession]);

  const signOutExpired = useCallback(() => void signOut(SIGNED_OUT), [signOut]);

  // Bunica: coada cererilor de ajutor trimite cât sesiunea e deschisă; legăturile se reîmprospătează o dată.
  useEffect(() => {
    if (!token || !elder) return undefined;
    startHelpQueue(token, signOutExpired);
    const current = sessionRef.current;
    if (current) {
      getFamily(token)
        .then(async (links) => {
          if (sessionRef.current?.token === token) applySession(await saveLinks(current, links));
        })
        .catch((caught: unknown) => {
          if (statusOf(caught) === 401) signOutExpired();
        });
    }
    return () => stopHelpQueue();
  }, [token, elder, applySession, signOutExpired]);

  /** Anunță o singură dată fiecare cerere deschisă nouă; ține minte doar id-urile încă din listă. */
  const announceFresh = useCallback(async (items: readonly InboxItem[]) => {
    const announced = announcedRef.current ?? (await loadAnnounced());
    const fresh = items.filter(isOpenHelp).map((item) => item.incidentId).filter((id) => !announced.has(id));
    const visible = new Set(items.map((item) => item.incidentId));
    const next = new Set([...announced].filter((id) => visible.has(id)));
    fresh.forEach((id) => next.add(id));
    const changed = fresh.length > 0 || next.size !== announced.size || announcedRef.current === null;
    announcedRef.current = next;
    if (changed) await saveAnnounced(next);
    if (fresh.length > 0) await announceNewRequest();
  }, []);

  const refreshInbox = useCallback(async () => {
    const current = sessionRef.current;
    if (!current) return;
    try {
      const items = await getInbox(current.token);
      if (sessionRef.current?.token !== current.token) return;
      setInbox({ items, error: '' });
      await announceFresh(items);
    } catch (error) {
      if (sessionRef.current?.token !== current.token) return;
      if (statusOf(error) === 401) await signOut(SIGNED_OUT);
      else setInbox((previous) => ({ ...previous, error: messageOf(error) }));
    }
  }, [announceFresh, signOut]);

  const inboxPoller = usePoller(refreshInbox, POLL_MS, session !== null && !elder);

  const onSignedIn = useCallback(async (result: AcceptResult): Promise<string | null> => {
    const next: Session = Object.freeze({
      token: result.token,
      memberId: result.memberId,
      name: result.name,
      family: result.family,
      role: result.role,
      helpers: result.helpers,
      supported: result.supported,
    });
    try {
      await saveSession(next);
    } catch {
      logoutDevice(result.token).catch(() => undefined);
      await clearAll();
      return SAVE_FAILED;
    }
    setLoginMessage({ error: '', info: '' });
    setInbox(EMPTY_INBOX);
    setRoute(startRoute(next));
    applySession(next);
    return null;
  }, [applySession]);

  /** „Ieși”: întâi serverul revocă dispozitivul, apoi telefonul uită sesiunea, chiar dacă serverul n-a răspuns. */
  const onLogout = useCallback(async () => {
    const current = sessionRef.current;
    if (!current || loggingOut) return;
    setLoggingOut(true);
    inboxPoller.stop();
    stopHelpQueue();
    try {
      await logoutDevice(current.token);
      await signOut('', LOGGED_OUT);
    } catch (error) {
      // 401: tokenul nu mai era valid, deci pe server nu a rămas nimic activ.
      if (statusOf(error) === 401) await signOut('', LOGGED_OUT);
      else await signOut(LOGOUT_UNCONFIRMED);
    } finally {
      setLoggingOut(false);
    }
  }, [inboxPoller, loggingOut, signOut]);

  const onTalked = useCallback(async (signalId: string) => {
    const current = sessionRef.current;
    if (!current) return;
    setPendingTalk((ids) => new Set(ids).add(signalId));
    try {
      await confirmTalked(current.token, signalId);
      inboxPoller.refresh();
    } catch (error) {
      if (statusOf(error) === 401) await signOut(SIGNED_OUT);
      else setInbox((previous) => ({ ...previous, error: messageOf(error) }));
    } finally {
      setPendingTalk((ids) => {
        const next = new Set(ids);
        next.delete(signalId);
        return next;
      });
    }
  }, [inboxPoller, signOut]);

  const backToInbox = useCallback(() => {
    setRoute({ name: 'inbox' });
    inboxPoller.refresh();
  }, [inboxPoller]);

  const home = useCallback(() => setRoute({ name: 'home' }), []);

  if (booting) {
    return (
      <View style={styles.boot}>
        <Text style={text.largeTitle}>Vatra</Text>
      </View>
    );
  }

  if (!session) {
    return (
      <LoginScreen initialError={loginMessage.error} initialInfo={loginMessage.info} onSignedIn={onSignedIn} />
    );
  }

  if (elder) {
    switch (route.name) {
      case 'helpNow':
        return (
          <HelpNowScreen
            key={route.requestId}
            session={session}
            requestId={route.requestId}
            send={route.send}
            onSend={() => setRoute({ ...route, send: true })}
            onBack={home}
            onPhones={() => setRoute({ name: 'helperPhones', back: route })}
            onSignedOut={signOutExpired}
          />
        );
      case 'check':
        return <CheckScreen session={session} onBack={home} onSignedOut={signOutExpired} />;
      case 'journal':
        return <JournalScreen session={session} onBack={home} onSignedOut={signOutExpired} />;
      case 'settings':
        return (
          <ElderSettingsScreen
            session={session}
            loggingOut={loggingOut}
            onBack={home}
            onHelpers={() => setRoute({ name: 'helpers' })}
            onPhones={() => setRoute({ name: 'helperPhones', back: null })}
            onLogout={() => void onLogout()}
          />
        );
      case 'helpers':
        return (
          <HelpersScreen
            session={session}
            onSessionChange={applySession}
            onBack={() => setRoute({ name: 'settings' })}
            onPhones={() => setRoute({ name: 'helperPhones', back: { name: 'helpers' } })}
            onSignedOut={signOutExpired}
          />
        );
      case 'helperPhones': {
        const back = route.back;
        return (
          <PhonesScreen
            session={session}
            group="helpers"
            backLabel={back ? 'Înapoi' : 'Setări'}
            onSessionChange={applySession}
            onBack={() => setRoute(back ?? { name: 'settings' })}
            onSignedOut={signOutExpired}
          />
        );
      }
      default:
        return (
          <ElderHomeScreen
            session={session}
            // Butonul alege o singură dată id-ul cererii: aceeași cerere și după „Scrie numărul”.
            onHelpNow={() => setRoute({ name: 'helpNow', requestId: randomUUID(), send: true })}
            onCall={() => setRoute({ name: 'helpNow', requestId: randomUUID(), send: false })}
            onCheck={() => setRoute({ name: 'check' })}
            onJournal={() => setRoute({ name: 'journal' })}
            onSettings={() => setRoute({ name: 'settings' })}
            onHelpers={() => setRoute({ name: 'helpers' })}
          />
        );
    }
  }

  switch (route.name) {
    case 'request':
      return (
        <RequestScreen
          key={route.incidentId}
          session={session}
          incidentId={route.incidentId}
          onBack={backToInbox}
          onSignedOut={signOutExpired}
        />
      );
    case 'phones':
      return (
        <PhonesScreen
          session={session}
          group="supported"
          backLabel="Cereri"
          onSessionChange={applySession}
          onBack={backToInbox}
          onSignedOut={signOutExpired}
        />
      );
    default:
      return (
        <InboxScreen
          session={session}
          items={inbox.items}
          error={inbox.error}
          notificationsAllowed={notificationsAllowed}
          pendingTalk={pendingTalk}
          loggingOut={loggingOut}
          onOpen={(incidentId) => setRoute({ name: 'request', incidentId })}
          onTalked={(signalId) => void onTalked(signalId)}
          onPhones={() => setRoute({ name: 'phones' })}
          onLogout={() => void onLogout()}
        />
      );
  }
}

const styles = StyleSheet.create({
  boot: { flex: 1, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.background },
});
