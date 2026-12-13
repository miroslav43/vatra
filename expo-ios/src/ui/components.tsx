// Piesele comune ale ecranelor, doar din React Native: ecranul cu derulare, cardul, butonul, mesajul,
// lista grupată (ca în Setările iOS). Iconițele vin din @expo/vector-icons (Ionicons, apropiate de cele Apple).

import { Ionicons } from '@expo/vector-icons';
import type { ReactNode } from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { colors, ELDER_TOUCH, MIN_TOUCH, radius, space, text } from './theme';

interface ScreenProps {
  /** Fără titlu, când îl ține cardul cu focul (ecranul bunicii). */
  readonly title?: string;
  readonly subtitle?: string;
  readonly backLabel?: string;
  readonly onBack?: () => void;
  readonly children: ReactNode;
}

export function Screen({ title, subtitle, backLabel = 'Înapoi', onBack, children }: ScreenProps) {
  return (
    <SafeAreaView style={styles.screen} edges={['top', 'left', 'right']}>
      <ScrollView
        contentContainerStyle={styles.content}
        keyboardShouldPersistTaps="handled"
        automaticallyAdjustKeyboardInsets
      >
        {onBack ? (
          <Pressable
            onPress={onBack}
            accessibilityRole="button"
            accessibilityLabel={backLabel}
            hitSlop={8}
            style={({ pressed }) => [styles.back, pressed && styles.pressed]}
          >
            <View style={styles.backInner}>
              <Ionicons name="chevron-back" size={22} color={colors.accent} />
              <Text style={styles.backText}>{backLabel}</Text>
            </View>
          </Pressable>
        ) : null}
        {title ? (
          <Text style={text.largeTitle} accessibilityRole="header">
            {title}
          </Text>
        ) : null}
        {subtitle ? <Text style={[text.meta, styles.subtitle]}>{subtitle}</Text> : null}
        {children}
      </ScrollView>
    </SafeAreaView>
  );
}

type CardTone = 'plain' | 'urgent' | 'closed';

export function Card({ tone = 'plain', children }: { readonly tone?: CardTone; readonly children: ReactNode }) {
  // Ca pe web și pe Android: o liniuță colorată sus, nu o bordură în stânga.
  return (
    <View style={[styles.card, tone === 'closed' && styles.cardClosed]}>
      {tone === 'urgent' ? <View style={styles.cardMark} /> : null}
      {children}
    </View>
  );
}

type ButtonKind = 'primary' | 'safe' | 'secondary' | 'danger';

interface ButtonProps {
  readonly label: string;
  readonly onPress: () => void;
  readonly kind?: ButtonKind;
  readonly disabled?: boolean;
  /** Varianta bunicii: 72 pt înălțime, text de 22. */
  readonly big?: boolean;
}

export function Button({ label, onPress, kind = 'primary', disabled = false, big = false }: ButtonProps) {
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityState={{ disabled }}
      style={({ pressed }) => [
        styles.button,
        big && styles.buttonBig,
        styles[kind],
        pressed && !disabled && styles.pressed,
        disabled && styles.disabled,
      ]}
    >
      <Text style={[styles.buttonText, big && styles.buttonTextBig, kind === 'secondary' && styles.secondaryText]}>
        {label}
      </Text>
    </Pressable>
  );
}

type MessageKind = 'error' | 'ok' | 'info';

/** Un mesaj pentru om; nimic dacă textul e gol. Erorile sunt anunțate de VoiceOver. */
export function Message({ textValue, kind }: { readonly textValue: string; readonly kind: MessageKind }) {
  if (!textValue) return null;
  return (
    <View
      style={[styles.message, styles[`message_${kind}`]]}
      accessibilityRole={kind === 'error' ? 'alert' : 'text'}
      accessibilityLiveRegion="polite"
    >
      <Text style={[text.body, kind === 'error' && styles.errorText, kind === 'ok' && styles.okText]}>{textValue}</Text>
    </View>
  );
}

export function SectionTitle({ children }: { readonly children: string }) {
  return (
    <Text style={[text.section, styles.sectionTitle]} accessibilityRole="header">
      {children}
    </Text>
  );
}

export function Group({ children }: { readonly children: ReactNode }) {
  return <View style={styles.group}>{children}</View>;
}

interface RowProps {
  readonly label: string;
  readonly onPress: () => void;
  readonly destructive?: boolean;
  readonly chevron?: boolean;
  readonly disabled?: boolean;
  readonly last?: boolean;
}

export function Row({ label, onPress, destructive = false, chevron = false, disabled = false, last = false }: RowProps) {
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityState={{ disabled }}
      style={({ pressed }) => [styles.row, !last && styles.rowSeparator, pressed && styles.rowPressed]}
    >
      <Text style={[text.body, styles.rowLabel, destructive && styles.destructive, disabled && styles.disabled]}>{label}</Text>
      {chevron ? <Ionicons name="chevron-forward" size={20} color={colors.chevron} /> : null}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: colors.background },
  content: { padding: space.l, paddingBottom: space.xl * 2, gap: space.m },
  back: { minHeight: MIN_TOUCH, justifyContent: 'center', alignSelf: 'flex-start' },
  backInner: { flexDirection: 'row', alignItems: 'center', gap: 2 },
  backText: { fontSize: 17, color: colors.accent },
  subtitle: { marginTop: -space.s },
  card: { backgroundColor: colors.surface, borderRadius: radius, padding: space.l, gap: space.s },
  cardMark: { width: 28, height: 4, borderRadius: 2, backgroundColor: colors.danger, marginBottom: space.xs },
  cardClosed: { opacity: 0.85 },
  button: {
    minHeight: MIN_TOUCH + 4,
    borderRadius: radius,
    paddingVertical: space.m,
    paddingHorizontal: space.l,
    alignItems: 'center',
    justifyContent: 'center',
  },
  buttonBig: { minHeight: ELDER_TOUCH, paddingVertical: space.l },
  buttonTextBig: { fontSize: 22, lineHeight: 28 },
  primary: { backgroundColor: colors.accent },
  danger: { backgroundColor: colors.danger },
  safe: { backgroundColor: colors.safe },
  secondary: { backgroundColor: colors.accentContainer },
  buttonText: { fontSize: 17, lineHeight: 22, fontWeight: '600', color: colors.surface, textAlign: 'center' },
  secondaryText: { color: colors.accent },
  pressed: { opacity: 0.75 },
  disabled: { opacity: 0.5 },
  message: { borderRadius: radius, padding: space.m },
  message_error: { backgroundColor: colors.dangerContainer },
  message_ok: { backgroundColor: colors.safeContainer },
  message_info: { backgroundColor: colors.surface },
  errorText: { color: colors.danger },
  okText: { color: colors.safe },
  sectionTitle: { marginTop: space.m },
  group: { backgroundColor: colors.surface, borderRadius: radius, overflow: 'hidden', marginTop: space.m },
  row: {
    minHeight: MIN_TOUCH + 4,
    paddingHorizontal: space.l,
    paddingVertical: space.m,
    flexDirection: 'row',
    alignItems: 'center',
  },
  rowSeparator: { borderBottomWidth: StyleSheet.hairlineWidth, borderBottomColor: colors.separator },
  rowPressed: { backgroundColor: colors.neutralButton },
  rowLabel: { flex: 1, color: colors.accent },
  destructive: { color: colors.danger },
});
