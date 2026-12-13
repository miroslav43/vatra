// Vatra pe iPhone: focul de pe ecranele principale, ca pe Android (ui/theme/Hearth.kt) și pe web.
// Pietrele, lemnele și cenușa sunt două imagini calculate o dată (assets/vatra/, sursa în design/vatra3d/);
// shaderul desenează peste ele ce se mișcă. Arde doar cât ecranul e deschis și aplicația e în față (~30 de
// cadre pe secundă); nemișcat la `still` și la „Reducere mișcare” din iOS. Starea: liniște = jar care
// mocnește, atenție = flacără, urgent = flacără mare și mai roșie, scut oprit = aproape stins.

import { Canvas, Fill, ImageShader, Shader, Skia, useImage } from '@shopify/react-native-skia';
import { useEffect, useRef, useState } from 'react';
import { AccessibilityInfo, AppState, StyleSheet, Text, View } from 'react-native';

import { HEARTH_SKSL } from './hearthShader';
import { colors } from './theme';

export type HearthState = 'calm' | 'attention' | 'urgent' | 'shieldOff';

const STATES: Readonly<Record<HearthState, { heat: number; flame: number; red: number }>> = Object.freeze({
  calm: { heat: 1, flame: 0.16, red: 0 },
  attention: { heat: 1, flame: 0.7, red: 0 },
  urgent: { heat: 1, flame: 0.95, red: 0.55 },
  shieldOff: { heat: 0.1, flame: 0, red: 0 },
});

const FRAME_MS = 33;
const BLEND_MS = 1500;
const STILL_TIME = 4.2;
const IMAGE_W = 840;
const IMAGE_H = 560;

const effect = Skia.RuntimeEffect.Make(HEARTH_SKSL);

interface Mix { heat: number; flame: number; red: number; dome: number }

/** Timpul focului și trecerea lină între stări; nimic nu se mișcă la `still`. */
function useFire(state: HearthState, dome: boolean, still: boolean) {
  const target: Mix = { ...STATES[state], dome: dome ? 1 : 0 };
  const [frame, setFrame] = useState({ time: STILL_TIME, mix: target });
  const mixRef = useRef<Mix>(target);
  const [reduced, setReduced] = useState(false);
  const [active, setActive] = useState(AppState.currentState === 'active');

  useEffect(() => {
    AccessibilityInfo.isReduceMotionEnabled().then(setReduced).catch(() => {});
    const motion = AccessibilityInfo.addEventListener('reduceMotionChanged', setReduced);
    const app = AppState.addEventListener('change', (next) => setActive(next === 'active'));
    return () => { motion.remove(); app.remove(); };
  }, []);

  const frozen = still || reduced;
  const key = `${state}|${dome}`;
  useEffect(() => {
    const from = { ...mixRef.current };
    if (frozen || !active) {
      mixRef.current = target;
      setFrame({ time: STILL_TIME, mix: target });
      return undefined;
    }
    const start = Date.now();
    const timer = setInterval(() => {
      const k = Math.min(1, (Date.now() - start) / BLEND_MS);
      const e = k * k * (3 - 2 * k);
      const mix: Mix = {
        heat: from.heat + (target.heat - from.heat) * e,
        flame: from.flame + (target.flame - from.flame) * e,
        red: from.red + (target.red - from.red) * e,
        dome: from.dome + (target.dome - from.dome) * e,
      };
      mixRef.current = mix;
      setFrame({ time: (Date.now() - start) / 1000 + 1, mix });
    }, FRAME_MS);
    return () => clearInterval(timer);
    // `target` se schimbă doar odată cu `key`.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, frozen, active]);

  return frame;
}

interface SceneProps {
  readonly state: HearthState;
  readonly width: number;
  readonly height: number;
  readonly dome?: boolean;
  readonly still?: boolean;
  readonly scrim?: boolean;
}

/** Doar focul. Decorativ: starea o spune textul de lângă el (vezi HearthCard). */
export function HearthScene({ state, width, height, dome = false, still = false, scrim = false }: SceneProps) {
  const lit = useImage(require('../../assets/vatra/lit.webp'));
  const mask = useImage(require('../../assets/vatra/mask.webp'));
  const { time, mix } = useFire(state, dome, still);
  if (!effect || !lit || !mask || width <= 0) return <View style={[styles.night, { width, height }]} />;
  return (
    <Canvas style={{ width, height }} pointerEvents="none">
      <Fill>
        <Shader
          source={effect}
          uniforms={{ R: [width, height], T: time, heat: mix.heat, flame: mix.flame, red: mix.red, dome: mix.dome, scrim: scrim ? 1 : 0 }}
        >
          <ImageShader image={lit} fit="none" x={0} y={0} width={IMAGE_W} height={IMAGE_H} tx="clamp" ty="clamp" />
          <ImageShader image={mask} fit="none" x={0} y={0} width={IMAGE_W} height={IMAGE_H} tx="clamp" ty="clamp" />
        </Shader>
      </Fill>
    </Canvas>
  );
}

interface CardProps {
  readonly state: HearthState;
  readonly title: string;
  readonly detail?: string;
  readonly height?: number;
  readonly dome?: boolean;
  readonly still?: boolean;
  readonly big?: boolean;
}

/**
 * Cardul principal al ecranelor: focul, cu propoziția de stare peste el (ca pe Android, HearthCard).
 * Propoziția e titlul ecranului pentru VoiceOver și se anunță când se schimbă.
 */
export function HearthCard({ state, title, detail, height = 186, dome = false, still = false, big = false }: CardProps) {
  const [width, setWidth] = useState(0);
  return (
    <View style={[styles.card, { height }]} onLayout={(event) => setWidth(Math.round(event.nativeEvent.layout.width))}>
      <View style={StyleSheet.absoluteFill} importantForAccessibility="no-hide-descendants" accessibilityElementsHidden>
        <HearthScene state={state} width={width} height={height} dome={dome} still={still} scrim />
      </View>
      <View style={styles.caption} accessible accessibilityRole="header" accessibilityLiveRegion="polite">
        <Text style={[styles.title, big && styles.titleBig]}>{title}</Text>
        {detail ? <Text style={styles.detail}>{detail}</Text> : null}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  night: { backgroundColor: colors.hearthNight },
  card: { borderRadius: 20, overflow: 'hidden', backgroundColor: colors.hearthNight, justifyContent: 'flex-end' },
  caption: { paddingHorizontal: 16, paddingBottom: 14, paddingTop: 36 },
  title: { fontSize: 24, lineHeight: 30, fontWeight: '700', color: '#ffffff' },
  titleBig: { fontSize: 32, lineHeight: 38 },
  detail: { fontSize: 15, lineHeight: 20, color: 'rgba(255,255,255,0.86)', marginTop: 2 },
});
