# Transcrierea în română în flux: comparație și recomandare

**Recomandare: Speechmatics real-time (`model="enhanced"`, `language="ro"`) ca serviciu principal și AssemblyAI streaming ca rezervă, pentru că Speechmatics dă text parțial în sub 500 ms și text final în ~0,7–2 s (din ~11 s de buget rămas după agenți), cu diarizare inclusă, la $0,80/oră și cu $100 credit fără card, iar AssemblyAI are `ro` în lista oficială de streaming, la $0,45/oră și cu $50 credit fără card.**

Dintre serviciile cu româna în flux, Speechmatics este singurul care își publică latența; pagina lui de limbi nu restrânge româna la batch. Planul C, fără rețea și fără cont, este `faster-whisper` local, pe ferestre de 4 s.

Decizia finală rămâne la H8, după S5: aceleași 20 s de sunet de telefon pe difuzor trec prin Speechmatics și prin AssemblyAI (vezi „Ce măsoară S5”).

## Comparație

Prețurile sunt de listă, plată la utilizare, consultate pe 12 decembrie 2026. „Neconfirmat” înseamnă că paginile deschise nu spun.

| Serviciu (sursă) | Română în flux | Python async: SDK sau protocol | PCM 16 kHz s16le | Latență documentată | Diarizare în flux | Preț pe minut | Cont și cheie | Riscuri |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [Speechmatics RT](https://docs.speechmatics.com/speech-to-text/languages) | **Da**: `ro` este listat, iar singura intrare marcată „doar batch” este `auto` | `speechmatics-rt` 1.3.0 (6 nov. 2026), `AsyncClient` asyncio nativ; WS implicit `wss://eu2.rt.speechmatics.com/v2` | Da: `AudioEncoding.PCM_S16LE`, `sample_rate=16000` | Parțiale <500 ms; finale ~0,7–2 s; `max_delay` între 0,7 și 4 s (implicit 4) | Da: `diarization="speaker"`, inclusă în preț | $0,0075 Standard ($0,45/h); $0,0133 Enhanced ($0,80/h) | $100 credit valabil 12 luni, fără card; cheia se face în portal | Pagina spune că limbile depind de cele „contractate”; SDK-ul are implicit 44,1 kHz, deci 16000 trebuie setat explicit |
| [AssemblyAI](https://www.assemblyai.com/docs/streaming/multilingual-transcription.md) | **Da**: `ro` este în cele 32 de limbi de streaming (`assemblyai-stt-3-7-realtime-agent`) | WS `wss://streaming.assemblyai.com/v3/ws`, cu mesajele `Begin`, `Turn` și `Termination`; SDK `assemblyai` (numele claselor diferă între paginile docs) | Da: `encoding=pcm_s16le` și `sample_rate=16000` sunt implicite | Neconfirmat | Da: `speaker_labels=true`, add-on de +$0,12/h (≈$0,002/min) | $0,005 (3.7-Realtime, $0,30/h); $0,0075 (Realtime-Agent, $0,45/h) | $50 credit, fără card; contul gratuit permite 5 fluxuri noi pe minut | Se facturează timpul în care conexiunea stă deschisă, nu sunetul trimis; latența nu este publicată |
| [Soniox](https://docs.soniox.com/stt/concepts/supported-languages) | **Da**: „All languages are available in both” (real-time și async) | WS `wss://stt-rt.soniox.com/transcribe-websocket`, cadre binare și config JSON; pachetul Python `soniox` (`SonioxClient`), cu exemplu async | Da: `pcm_s16le`, `sample_rate`, `num_channels` | Neconfirmat (doar „low latency”) | Da: `enable_speaker_diarization`, inclusă în preț | $0,002 ($0,12/h) | Cont în `console.soniox.com`, cheie pe proiect; credit gratuit neconfirmat | Nu publică cifre de latență; creditul gratuit nu este confirmat |
| [Azure AI Speech](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/language-support?tabs=stt) | **Da**: `ro-RO` este bifat la „Real-time transcription” | `azure-cognitiveservices-speech`; evenimentele `transcribing` și `transcribed` vin pe callback-uri, nu prin asyncio | Neconfirmat aici (exemplele deschise citesc fișiere WAV) | Neconfirmat | Da: `ConversationTranscriber` dă `Guest-1`, `Guest-2`; restricțiile pe limbă sunt neconfirmate | $0,0167 ($1/h, S1, westeurope); diarizarea este un add-on taxat „per feature” | Nivelul F0 dă 5 h/lună gratuit; contul Azure cere card, telefon și cont Microsoft (cu $200 credit pe 30 de zile) | Contul se face mai greu (verificare cu card); callback-urile rulează pe alte fire decât bucla asyncio |
| [Google STT v2, Chirp 3](https://docs.cloud.google.com/speech-to-text/v2/docs/speech-to-text-supported-languages) | **Da**: `ro-RO` cu `chirp_3` în locația `eu`; [Chirp 3](https://docs.cloud.google.com/speech-to-text/v2/docs/chirp_3-model) suportă `StreamingRecognize` | gRPC `StreamingRecognize` (V2); clientul async este neconfirmat aici | Da: exemplul de streaming folosește LINEAR16 la 16 kHz | Neconfirmat (doar reglajul „endpointing sensitivity”) | **Nu** în `StreamingRecognize` | $0,016 (tariful Standard V2, 0–500k min; `chirp_3` nu este numit explicit) | Proiect GCP, facturare, cont de serviciu; $300 credit pentru clienți noi | Un flux ține cel mult 5 min, cu cadre de cel mult 25 KB; nu merge pe endpoint-ul `global`; configurarea durează |
| [Deepgram](https://developers.deepgram.com/docs/models-languages-overview) | **Neclar**: `ro` apare la nova-3 și nova-2, iar nova-3 este „batch or streaming”, dar fără tabel pe limbi | WS `wss://api.deepgram.com/v1/listen`; `deepgram-sdk` (`listen.v1.connect`); varianta async este neconfirmată | Da: `encoding=linear16`, `sample_rate` | Neconfirmat | Da: `diarize_model` (`diarize` este depreciat), +$0,002/min | $0,0048 (nova-3, o limbă) | $200 credit, fără card | Româna în streaming trebuie încercată efectiv |
| [ElevenLabs Scribe realtime](https://elevenlabs.io/docs/api-reference/speech-to-text/v-1-speech-to-text-realtime.md) | **Neclar**: `ron` este listat pentru Scribe v2 și v3 (batch, nivelul „Excellent ≤5% WER”); lista pentru realtime nu este pe paginile deschise | WS `wss://api.elevenlabs.io/v1/speech-to-text/realtime` cu antetul `xi-api-key`; sunetul pleacă în base64, în JSON | Da: `pcm_16000` (implicit) | ~150 ms median până la textul „committed” (Scribe v2 Realtime) | Da: `diarize=true` produce `diarized_transcript` | $0,0037 ($0,22/h) | Planul Free include ore de realtime, dar pagina se contrazice (2,5 sau 4,5 h) | ID-ul modelului diferă între pagini (`scribe_v2_realtime` sau `scribe_v3_live`); commit implicit `manual` |
| [OpenAI Realtime transcription](https://developers.openai.com/api/docs/guides/realtime-transcription) | **Neclar**: [`gpt-live-transcribe`](https://developers.openai.com/api/docs/models/gpt-live-transcribe) nu își listează limbile | WS `wss://api.openai.com/v1/realtime?intent=transcription`; `session.update`, apoi `input_audio_buffer.append` (base64); vin `...input_audio_transcription.delta` și `.completed` | Exemplul folosește `audio/pcm` la 24 kHz; 16 kHz este neconfirmat | Neconfirmat (reglajul `delay`, de la `minimal` la `xhigh`) | **Nu** | $0,017 | Cont pe platformă; credit gratuit neconfirmat | Nu are VAD pe server, deci aplicația închide singură turele (`commit`); sunetul trebuie reeșantionat la 24 kHz |
| [Gladia](https://docs.gladia.io/chapters/language/supported-languages) | **Da, dedus**: transcrierea live folosește doar [`solaria-1`](https://docs.gladia.io/chapters/live-stt/getting-started), iar `ro` este bifat pentru Solaria-1 | `POST /v2/live` întoarce URL-ul WS; mesaje `transcript` cu `is_final` | Da: `wav/pcm`, 16000 Hz, 16 biți, 1 canal | Neconfirmat | Add-on de 0,11 €/h; pagina listează și „Live diarization”, ceea ce se contrazice | ≈0,0072 € (0,43 €/h, Solaria-1) | 50 € credit pe un an; cardul este neconfirmat | Solaria-3, mai ieftin, nu are română |
| [Whisper API pe ferestre de 3–5 s](https://developers.openai.com/api/docs/guides/speech-to-text) | Pe ferestre, nu în flux; `whisper-1` are 98 de limbi, iar [tokenizer-ul Whisper](https://github.com/openai/whisper/blob/main/whisper/tokenizer.py) conține `"ro"` | Un apel HTTP pe fereastră (fișier de cel mult 25 MB, WAV) | Da, ca WAV | Neconfirmat (timpul pe cerere) | Nu (`whisper-1`); `gpt-4o-transcribe-diarize` merge doar pe fișiere | $0,006 | Cont OpenAI | Cuvintele de la marginea ferestrei se taie; latența este fereastra plus cererea |
| [faster-whisper local](https://github.com/SYSTRAN/faster-whisper) | Pe ferestre, nu în flux; aceleași modele Whisper (`ro`) | `faster-whisper` v1.2.1 (31 oct. 2025), `WhisperModel(..., device="cpu", compute_type="int8")`; nu face streaming nativ | Da (WAV sau vector numpy) | Benchmark oficial: 13 min de sunet în 1 min 42 s (`small`, int8, 8 fire, i7-12700K); timpul pe o fereastră de 4 s este neconfirmat | Nu | $0 | Fără cont | Acuratețea pe română cu `small` este neconfirmată; depinde de CPU-ul laptopului; singura variantă care merge fără rețea |

**Bugetul, în cifre:** 15 s − ~4 s pentru agenți ≈ 11 s pentru captură, rețea și transcriere. Cu Speechmatics și `max_delay=2.0`, textul final vine la cel mult ~2 s după ce se termină replica; pentru acest reglaj, docs dau o pierdere de acuratețe de ~1% față de batch. Pe ferestre de 4 s, replica poate aștepta până la o fereastră întreagă, plus procesarea, iar cuvintele de la margine se pot tăia.

## Cum se integrează (Speechmatics, în spatele lui `make_stt()`)

Ce face schița: se deschide un `AsyncClient`, se configurează sesiunea pentru română la 16 kHz, cadrele binare de pe WebSocket-ul `/v1/companion/call` merg direct în `send_audio`, iar fiecare text final devine un segment pentru Triaj. Textele parțiale (`ADD_PARTIAL_TRANSCRIPT`) pot fi revizuite, deci servesc cel mult la afișare și nu se loghează, ca orice conținut al apelului. Textele finale (`ADD_TRANSCRIPT`) nu se mai schimbă și devin `CALL_SEGMENT`. Numele sunt cele din quickstart și din sursa SDK-ului `speechmatics-rt` 1.3.0.

```python
# pip install speechmatics-rt
import asyncio, os
from speechmatics.rt import (AsyncClient, AudioEncoding, AudioFormat, ServerMessageType,
                             SpeakerDiarizationConfig, TranscriptionConfig, TranscriptResult)

FMT = AudioFormat(encoding=AudioEncoding.PCM_S16LE, sample_rate=16000, chunk_size=4096)  # implicit SDK: 44100
CFG = TranscriptionConfig(model="enhanced", language="ro", enable_partials=True, max_delay=2.0,
                          diarization="speaker", speaker_diarization_config=SpeakerDiarizationConfig(max_speakers=2))

async def run_stt(ws, segments: asyncio.Queue):          # ws = WebSocket-ul FastAPI al telefonului
    async with AsyncClient(api_key=os.environ["STT_API_KEY"], url=os.getenv("STT_URL")) as client:
        @client.on(ServerMessageType.ADD_PARTIAL_TRANSCRIPT)    # <500 ms, se poate revizui
        def on_partial(msg): pass   # opțional, doar pentru afișare; conținutul nu intră în log
        @client.on(ServerMessageType.ADD_TRANSCRIPT)            # final, ~0,7–2 s, nu se mai schimbă
        def on_final(msg):
            r = TranscriptResult.from_message(msg)
            spk = next((a.speaker for x in r.results for a in (x.alternatives or []) if a.speaker), None)
            segments.put_nowait({"speaker": spk, "text": r.metadata.transcript})  # devine CALL_SEGMENT
        await client.start_session(transcription_config=CFG, audio_format=FMT)
        async for frame in ws.iter_bytes():                    # PCM s16le, 16 kHz, mono, de la telefon
            await client.send_audio(frame)
        await client.stop_session()                            # trimite EndOfStream, așteaptă EndOfTranscript
```

Note:

- În practică, bucla `iter_bytes()` trebuie să sară peste cadrele text (`call_started`, `call_ended`), deja tratate în `routes_companion.py`.
- `url=None` folosește `SPEECHMATICS_RT_URL` sau endpoint-ul EU implicit.
- Handler-ele sunt sincrone, așa că pun textul în coadă cu `put_nowait`.
- Eticheta vorbitorului vine din `alternatives[].speaker`; formatul ei exact este neconfirmat aici. Codul o leagă de `elder` sau `other`, de exemplu după cine vorbește primul.
- Pentru rezervă, AssemblyAI pe WS brut: cadre binare PCM către `wss://streaming.assemblyai.com/v3/ws?speech_model=assemblyai-stt-3-7-realtime-agent&sample_rate=16000&speaker_labels=true`, cu cheia în antetul `Authorization`. Modelul implicit este `universal-3-6-pro`, deci `speech_model` trebuie dat explicit. Mesajele `Turn` cu `end_of_turn: true` sunt textul final; celelalte `Turn` sunt parțiale. Sesiunea se închide cu `{"type": "Terminate"}`, ca să nu fie facturat timpul liber.

## Ce trebuie să facă echipa (banda B, până la H8)

1. **Speechmatics:**
   - faceți cont în [portal](https://portal.speechmatics.com) ($100 credit, fără card);
   - creați cheia la *Settings → API keys* (`portal.speechmatics.com/settings/api-keys`);
   - puneți cheia în `infra/.env` ca `STT_API_KEY`, nu în repo și nu în chat.
2. **AssemblyAI** (rezerva):
   - faceți cont pe assemblyai.com ($50 credit, fără card) și copiați cheia din dashboard; pașii exacți din dashboard sunt neconfirmați aici;
   - puneți cheia ca `STT_FALLBACK_API_KEY`.
3. Rulați S5 în prima oră cu `language="ro"`. Dacă Speechmatics respinge limba, pentru că pagina spune că limbile depind de contract, treceți pe AssemblyAI fără să mai așteptați H8.
4. `pip install speechmatics-rt` intră în dependențele backend-ului doar în WP-B2b.

**Variabile de mediu:**

| Variabilă | Valoare |
| --- | --- |
| `STT_PROVIDER` | `fake`, `speechmatics`, `assemblyai` sau `whisper_local` |
| `STT_API_KEY` | Cheia Speechmatics |
| `STT_FALLBACK_API_KEY` | Cheia AssemblyAI |
| `STT_URL` | Opțional; implicit `wss://eu2.rt.speechmatics.com/v2`, în UE, fără altă variabilă de regiune |
| `STT_LANGUAGE` | `ro` |

Dacă s-ar alege Azure, ar mai trebui `STT_REGION` sau endpoint-ul resursei.

## Ce măsoară S5

- Același clip de 20 s, înregistrat de pe difuzor, trece prin Speechmatics (`enhanced`, `max_delay=2.0`) și prin AssemblyAI.
- Se cronometrează timpul de la sfârșitul replicii-cheie până la textul final.
- Se verifică dacă cuvintele-cheie ies corect: „cod”, „card”, „cont sigur”, „mutați banii”.
- Se verifică dacă diarizarea separă vocea bunicii, aproape de microfon, de vocea din difuzor. Niciun furnizor nu documentează acest caz.

## Surse (toate consultate pe 12 decembrie 2026)

- Azure: [language support (STT)](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/language-support?tabs=stt), [pagina de preț](https://azure.microsoft.com/en-us/pricing/details/cognitive-services/speech-services/) (sumele nu apar fără JavaScript; ele vin din [API-ul oficial Azure Retail Prices](https://prices.azure.com/api/retail/prices), westeurope, meterele „S1 Speech To Text” și „S1 Speech to Text Enhanced Feature Audio”), [quickstart diarizare în timp real (Python)](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/get-started-stt-diarization?pivots=programming-language-python), [contul Azure gratuit](https://azure.microsoft.com/en-us/pricing/purchase-options/azure-account)
- Google: [limbi suportate v2](https://docs.cloud.google.com/speech-to-text/v2/docs/speech-to-text-supported-languages), [modelul Chirp 3](https://docs.cloud.google.com/speech-to-text/v2/docs/chirp_3-model), [preț](https://cloud.google.com/speech-to-text/pricing), [cote și limite v2](https://docs.cloud.google.com/speech-to-text/v2/quotas)
- Deepgram: [modele și limbi](https://developers.deepgram.com/docs/models-languages-overview), [language](https://developers.deepgram.com/docs/language), [live streaming audio](https://developers.deepgram.com/docs/live-streaming-audio), [referința API pentru streaming](https://developers.deepgram.com/reference/speech-to-text/listen-streaming), [preț](https://deepgram.com/pricing)
- Speechmatics: [limbi](https://docs.speechmatics.com/speech-to-text/languages), [supported languages](https://docs.speechmatics.com/introduction/supported-languages), [quickstart realtime](https://docs.speechmatics.com/speech-to-text/realtime/quickstart), [output și latență](https://docs.speechmatics.com/speech-to-text/realtime/output), [diarizare realtime](https://docs.speechmatics.com/speech-to-text/realtime/realtime-diarization), [preț](https://www.speechmatics.com/pricing), [speechmatics-rt pe PyPI](https://pypi.org/project/speechmatics-rt/), [sursa SDK-ului (`sdk/rt`)](https://github.com/speechmatics/speechmatics-python-sdk)
- AssemblyAI: [streaming multilingv (32 de limbi)](https://www.assemblyai.com/docs/streaming/multilingual-transcription.md), [modele de streaming](https://www.assemblyai.com/docs/streaming/universal-streaming.md), [quickstart streaming](https://www.assemblyai.com/docs/universal-streaming), [quickstart transcriere în flux](https://assemblyai.com/docs/streaming/getting-started/transcribe-streaming-audio.md), [referința API streaming](https://www.assemblyai.com/docs/api-reference/streaming-api/universal-streaming), [limbi pentru fișiere](https://www.assemblyai.com/docs/getting-started/supported-languages), [preț](https://www.assemblyai.com/pricing)
- ElevenLabs: [speech to text](https://elevenlabs.io/docs/capabilities/speech-to-text), [API realtime](https://elevenlabs.io/docs/api-reference/speech-to-text/v-1-speech-to-text-realtime.md), [modele](https://elevenlabs.io/docs/overview/models), [preț API](https://elevenlabs.io/pricing/api)
- OpenAI: [realtime transcription](https://developers.openai.com/api/docs/guides/realtime-transcription), [gpt-live-transcribe](https://developers.openai.com/api/docs/models/gpt-live-transcribe), [speech to text](https://developers.openai.com/api/docs/guides/speech-to-text), [preț](https://developers.openai.com/api/docs/pricing), [tokenizer-ul Whisper](https://github.com/openai/whisper/blob/main/whisper/tokenizer.py)
- Soniox: [limbi](https://docs.soniox.com/stt/concepts/supported-languages), [transcriere în timp real](https://docs.soniox.com/stt/rt/real-time-transcription), [API WebSocket](https://docs.soniox.com/stt/api-reference/websocket-api), [get started](https://docs.soniox.com/stt/get-started), [preț](https://soniox.com/pricing)
- Gladia: [limbi](https://docs.gladia.io/chapters/language/supported-languages), [live STT](https://docs.gladia.io/chapters/live-stt/getting-started), [preț](https://www.gladia.io/pricing)
- faster-whisper: [README și benchmark](https://github.com/SYSTRAN/faster-whisper), [ultima versiune](https://github.com/SYSTRAN/faster-whisper/releases) (v1.2.1, 31 oct. 2025)
