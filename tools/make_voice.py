#!/usr/bin/env python3
"""Makes what the app says: a list and a packed recording for each voice, in app/src/main/assets/voice.

    ELEVENLABS_API_KEY=... python3 tools/make_voice.py female|male TAKES_DIR EARS_DIR [--takes 2]

The voices are Bella and Eric of ElevenLabs. Every recording is kept in TAKES_DIR as it came and is never asked for twice, so that
one word can be done again without paying for the rest, and without a key the same takes give the same voice. EARS_DIR holds
model_quantized.onnx and vocab.json of huggingface.co/onnx-community/wav2vec2-lv-60-espeak-cv-ft-ONNX, which hears the sounds in a
recording. Needs numpy, scipy and onnxruntime, and elevenlabs where something is still to be recorded.

All that the drills ask for is recorded as one phrase, several times over, and the best take is kept: one in which every sound is
heard, and the name of the key is told surely from the others through a small speaker and noise ("B", "D", "E", "G" and "C" differ
in nothing but how they begin), that does not creak, is not slow, and is no higher or lower than the voice usually is. The name is
then made as loud as what goes before it, and its consonant a little louder and brighter. SpokenPromptsTest checks that nothing
the app says is missing here, and SpeechTest how it sounds.

The first line of a list says how many samples make a second. Then there is a line for each recording: what is said, where in the
packed file it begins, and how many samples it has. RecordedWords.kt reads them, and make_sounds.py says how they are packed.
"""
import argparse, base64, itertools, json, os, random, zlib
from concurrent.futures import ThreadPoolExecutor
from multiprocessing import Pool
import numpy as np
import onnxruntime
from scipy import ndimage, signal
import make_sounds

VOICES = {'female': 'hpp4J3VqNfWAUOO0d1Us', 'male': 'cjVigY5qzO86Huf0OWal'}
MODEL = 'eleven_v4'
RATE = 24000
LOUDNESS = -17.  # dB below full scale, of the loud part of a phrase
PEAK = .8
QUIETER = 42.  # dB: so far under the voice is the noise that packing it small adds

# --- What there is to say, as the app writes it.

WHITE = list('cdefgab')
BLACK = ['c sharp', 'd flat', 'd sharp', 'e flat', 'f sharp', 'g flat', 'g sharp', 'a flat', 'a sharp', 'b flat']
FINGERS = '12345'


def quick():
    """The prompts: a player who listens cannot play before the last word of one."""
    for hand in ('right', 'left'):
        yield hand
        yield from (f'{hand} {finger}' for finger in FINGERS)
        yield from (f'{hand}, {note}' for note in WHITE + BLACK)
        yield from (f'{hand} {finger}, {note}' for finger in FINGERS for note in WHITE)
    yield from (f'both {finger}, {note}' for finger in FINGERS for note in WHITE)
    yield from (f'back to {note}' for note in WHITE)
    yield from (f'right, {low} and {high}' for low, high in itertools.combinations(FINGERS, 2))
    # No drill asks for these alone. With them a prompt that nobody has thought of yet can still be put together.
    yield from WHITE + BLACK + ['both'] + [f'both {finger}' for finger in FINGERS]


def held():
    """Hold a key and play another: said in one breath and cut at the comma in the middle, as all of them would be too many."""
    left = {}
    for hand, root, first, then in itertools.product(('right', 'left'), range(4), range(5), range(5)):
        note = [WHITE[(root + (f if hand == 'right' else 4 - f)) % 7] for f in (first, then)]
        if first != then: left.setdefault(f'{hand}, hold {note[0]} with {first + 1}', []).append(f'then {then + 1}, {note[1]}')
    said = {}
    for begun, ends in left.items():
        end = min(ends, key=lambda e: said.get(e, 0))
        said[end] = said.get(end, 0) + 1
        yield f'{begun}, {end}'
    # Every end there is has to be said once.
    for begun, ends in left.items():
        for end in ends:
            if end not in said:
                said[end] = 1
                yield f'{begun}, {end}'


CALM = ['wrong hand', 'wrong finger', 'round complete', *('step done. next: ' + step for step in (
    'letters only', 'finger + key', 'both hands', 'runs', 'staff notes', 'staff pairs', 'rhythm', 'bass staff notes', 'scale, right hand', 'scale, left hand')),
    'step done. that is every step so far', 'hold the lowest c', 'now a higher c', 'now a black key', "that wasn't a c", 'hold a higher c', 'hold a black key',
    'too far apart', 'spacing looks off', 'depth looks off', 'lined up', 'keyboard found', "didn't catch that"]

SPELT = {'1': 'one', '2': 'two', '3': 'three', '4': 'four', '5': 'five', '+': 'and'}


def halves(text):
    """What it is recorded as."""
    return [text.split(', then ')[0], 'then ' + text.split(', then ')[1]] if ', then ' in text else [text]


def asked_for(text):
    """How it is written for the voice. Without its comma a prompt is said in one go, as somebody calls it out."""
    if ' hold ' not in text and text not in CALM: text = text.replace(',', '')
    words = [SPELT.get(w.strip(',.:'), w.strip(',.:')) + (w[-1] if w[-1] in ',.:' else '') for w in text.split(' ')]
    names = [i for i, w in enumerate(words) if w.strip(',') in WHITE and (i == len(words) - 1 or words[i + 1] in ('sharp', 'flat', 'with') or w.endswith(','))]
    words = [w.upper() if i in names else w for i, w in enumerate(words)]
    said = ' '.join(words)
    return '. '.join(s[0].upper() + s[1:] for s in said.split('. ')) + '.'


# --- Recording.

def recorded(voice, folder, take, texts):
    """A take of each of the texts, or of either half of one that is said in two: (text, sound)."""
    texts, lots = sorted(texts), []
    random.Random(take).shuffle(texts)
    kinds = [t for t in texts if ' hold ' in t], [t for t in texts if t in CALM], [t for t in texts if ' hold ' not in t and t not in CALM]
    for many, some, before in zip((6, 9, 12), kinds, ('[speaking fast] ', '', '[speaking fast] ')):
        for lot in (some[i:i + many] for i in range(0, len(some), many)):
            text = before + '\n\n'.join(map(asked_for, lot))
            lots.append((lot, text, os.path.join(folder, '%s-%d-%08x' % (voice, take, zlib.crc32(text.encode())))))
    with ThreadPoolExecutor(4) as several:
        list(several.map(lambda lot: os.path.exists(lot[2] + '.json') or ask(VOICES[voice], lot[1], take, lot[2]), lots))
    for lot, text, name in lots:
        with open(name + '.json') as f: told = json.load(f)
        lines = [half for t in lot for half in halves(asked_for(t))]
        yield from zip([half for t in lot for half in halves(t)], cut(np.fromfile(name + '.pcm', '<i2') / 32768, text, lines, told))


def ask(voice, text, seed, name):
    from elevenlabs import ElevenLabs, VoiceSettings  # it reads ELEVENLABS_API_KEY
    got = ElevenLabs().text_to_speech.convert_with_timestamps(voice_id=voice, text=text, model_id=MODEL, output_format='pcm_24000', seed=seed,
        voice_settings=VoiceSettings(stability=.5, similarity_boost=.8))
    letters = got.alignment
    if ''.join(letters.characters) != text: raise SystemExit('the letters told are not the ones asked for: ' + text)
    with open(name + '.pcm', 'wb') as f: f.write(base64.b64decode(got.audio_base_64))
    with open(name + '.json', 'w') as f:
        json.dump({'text': text, 'from': letters.character_start_times_seconds, 'to': letters.character_end_times_seconds}, f)
    print('recorded', len(text), 'characters', flush=True)


# --- Cutting.

def steps(x, ms=5):
    """How loud x is, in dB, in steps of ms; and how many samples a step has."""
    n = int(RATE * ms / 1000)
    m = len(x) // n
    return 10 * np.log10((x[:m * n].reshape(m, n) ** 2).mean(1) + 1e-10), n


def quiets(x, under, least):
    """Where it is quiet for at least so long, in samples."""
    db, n = steps(x)
    quiet = np.concatenate([[0], db < db.max() - under, [0]]).astype(int)
    turns = np.nonzero(np.diff(quiet))[0].reshape(-1, 2) * n
    return [(int(a), int(b)) for a, b in turns if b - a >= least * RATE]


def cut(x, text, lines, told):
    """Each line of a recording. The times of the letters say about where it is; the quiet around it says exactly."""
    at, places = 0, []
    for line in lines:
        at = text.index(line, at)
        places.append((int(told['from'][at] * RATE), int(told['to'][at + len(line) - 1] * RATE)))
        at += len(line)
    between = quiets(x, 50, .05)  # the end of an "F" is 40 dB under the vowel before it
    for i, (a, b) in enumerate(places):
        before, after = places[i - 1][1] if i else 0, places[i + 1][0] if i + 1 < len(places) else len(x)
        here = [q for q in between if q[1] > before - .15 * RATE and q[0] < a + .12 * RATE]
        a = max(here, key=lambda q: min(q[1], a + .2 * RATE) - max(q[0], before - .15 * RATE))[1] if here else (before + a) // 2
        here = [q for q in between if q[1] > b - .12 * RATE and q[0] < after + .12 * RATE]
        b = max(here, key=lambda q: min(q[1], after + .2 * RATE) - max(q[0], b - .15 * RATE))[0] if here else (b + after) // 2
        yield tight(x[max(0, a - int(.02 * RATE)):b + int(.04 * RATE)], lines[i].count('. ') + lines[i].count(': '))


def tight(x, stops, comma=.05, stop=.22):
    """With the rests in it as short as those the app leaves between two recordings. So many of them, the longest, are full stops."""
    rests = [q for q in quiets(x, 44, .05) if q[0] > 0 and q[1] < len(x) - .02 * RATE]
    long = sorted(rests, key=lambda q: q[0] - q[1])[:stops]
    out, at, fade = [], 0, int(.008 * RATE)
    for a, b in rests:
        keep = int((stop if (a, b) in long else comma) * RATE)
        if b - a <= keep + fade: continue
        left, right = a + (keep + fade) // 2, b - (keep + fade) // 2
        y = x[at:left].copy()
        y[-fade:] = y[-fade:] * np.linspace(1, 0, fade) + x[right:right + fade] * np.linspace(0, 1, fade)
        out.append(y)
        at = right + fade
    return np.concatenate(out + [x[at:]])


# --- Hearing. A sound is known by any of the signs the recogniser may write it with, the longest of them first. The "t" of a
# hand has to be a clear one: run into the next word as a "d", it makes "right E" a "right D".

SIGNS = {
    'A': 'eɪ ei ɛɪ æi ee eə', 'Y': 'aɪ ai ɑɪ ɔɪ', 'O': 'oʊ əʊ ou ɔʊ o ɔ', 'J': 'dʒ tʃ tɕ dʑ dZ tS ts. ʒ ʑ ʐ ɟ', 'X': 'ɔːɹ oːɹ ʊɹ ɔː oː ɔ o', 'Q': 'ɑːɹ ɑː ɑ aː a ɒ ä ɔː ɔ ɐ ʌ ə',
    'I': 'i ɪ ᵻ ɨ ĩ y ɯ ʉ', 'E': 'ɛ æ e a ɐ ə ɜ ʌ', 'Æ': 'æ a ɛ ɐ ʌ e', 'V': 'ʌ ɐ ə ɔ ɑ a ɒ ɜ', 'U': 'u ʊ ʉ ə ɨ ɯ ɪ ᵻ y', 'W': 'aʊ au æ a ɑ', 'R': 'ɹ r ɾ w ʁ ɻ ɚ ɜ',
    'S': 's ʃ ɕ θ ʂ z ç', '2': 'ʃ ʂ ɕ ʒ ʐ s', 'Z': 'z s ʒ', 'F': 'f v ɸ θ', 'v': 'v f ð β w b', 'Θ': 'θ f s t ð v d', 'D': 'd t ð ɾ ɖ ʈ l n θ', 'T': 't d ʔ ɾ θ ʈ', 't': 't ʔ',
    'B': 'b p β v ʋ w m', 'P': 'p b t k', 'K': 'k ɡ t q c', 'L': 'l ɫ ɭ ʎ w ɹ', 'N': 'n ŋ m ɲ ɳ', 'M': 'm n ŋ', 'w': 'w ʋ v b o', 'H': 'h ʔ j ɣ x ɦ',
}
NAMES = {'c': ['SI'], 'd': ['DI'], 'e': ['I', 'HI'], 'f': ['EF', 'HEF'], 'g': ['JI'], 'a': ['A', 'AI', 'HA'], 'b': ['BI']}
NAMES.update({black: [w + rest for w in NAMES[black[0]] for rest in (('2QP', '2Q') if 'sharp' in black else ('FLET', 'FLE', 'BLET'))] for black in BLACK})
WORDS = {k: v.split() for k, v in {
    'right': 'RYt RY', 'left': 'LEFt LEF', 'both': 'BOΘ BO', '1': 'wVN', '2': 'TU U', '3': 'ΘRI', '4': 'FX FXR', '5': 'FYv FY', 'back': 'BÆK', 'to': 'TU U', 'and': 'EN END VN N', 'hold': 'HOLD HOL OL OLD',
    'with': 'wIΘ wI', 'then': 'DEN EN', 'wrong': 'RQN', 'hand': 'HÆND HÆN', 'hands': 'HÆNDZ HÆNZ', 'finger': 'FINKR FINR FINKE FINKV', 'round': 'RWND RWN', 'complete': 'KVMPLIT KVMPLI KMPLIT', 'step': 'STEP STE',
    'done': 'DVN', 'next': 'NEKST NEKS NES', 'that': 'DÆT DÆ', 'is': 'IZ', 'every': 'EvRI', 'so': 'SO', 'far': 'FQR FQ', 'letters': 'LETRZ LETEZ', 'only': 'ONLI', '+': 'EN END VN N', 'key': 'KI', 'runs': 'RVNZ', 'staff': 'STÆF',
    'notes': 'NOTS NOS', 'pairs': 'PERZ PEZ', 'rhythm': 'RIDEM RIDM', 'bass': 'BAS', 'scale': 'SKAL SKAEL', 'the': 'DV DI V', 'lowest': 'LOIST LOEST LOES', 'c': 'SI', 'now': 'NW', 'a': 'V A', 'higher': 'HYR HYER HYE',
    'black': 'BLÆK LÆK', "wasn't": 'wVZENT wVZEN wVZNT wVZN', 'too': 'TU', 'apart': 'VPQRT VPQT VPQR', 'spacing': 'SPASIN', 'looks': 'LUKS LUK', 'off': 'QF', 'depth': 'DEPΘ DEΘ', 'lined': 'LYND LYN', 'up': 'VP',
    'keyboard': 'KIBXRD KIBXD KIBXR', 'found': 'FWND FWN', "didn't": 'DIDENT DIDEN DIDNT DIDN DINT', 'catch': 'KÆJ'}.items()}
ROOM = .2  # s of quiet before and after


def around(text):
    """The words before the name of a key, the name, or '' where there is none that matters, and the words after it."""
    words = [w.strip(',.:') for w in text.split(' ')]
    at = [i for i, w in enumerate(words) if w in WHITE] if text not in CALM else []
    if not at: return words, '', []
    end = at[0] + (2 if at[0] + 1 < len(words) and words[at[0] + 1] in ('sharp', 'flat') else 1)
    return words[:at[0]], ' '.join(words[at[0]:end]), words[end:]


def sounds(words):
    """Every way to say these words."""
    return [''.join(w) for w in itertools.product(*(WORDS[w] for w in words))]


class Ears:
    def __init__(self, folder):
        with open(os.path.join(folder, 'vocab.json')) as f: vocabulary = json.load(f)
        alone = onnxruntime.SessionOptions()
        alone.intra_op_num_threads = 1  # there is one of these for each processor
        self.model = onnxruntime.InferenceSession(os.path.join(folder, 'model_quantized.onnx'), alone, providers=['CPUExecutionProvider'])
        self.nothing = vocabulary['<pad>']
        # Signs of two letters are not those of one: "eɪ" is no "e".
        long = [s for signs in SIGNS.values() for s in signs.split() if len(s) > 1 and s[1] not in ':ː']
        def is_a(sign, one): return sign.startswith(one) and (len(one) > 1 or not any(sign.startswith(s) for s in long if s[0] == one[0]))
        self.known = {k: i + 1 for i, k in enumerate(SIGNS)}
        self.members = [[n for sign, n in vocabulary.items() if any(is_a(sign, one) for one in signs.split())] for signs in SIGNS.values()]

    def hears(self, x, noise=None):
        """How likely each sound is, or none, in every 20 ms: as it is, or from a small speaker beside the ear with a noise so many dB under it."""
        y = np.pad(x, int(ROOM * RATE))
        if noise:
            small = signal.butter(2, [380, 7200], 'band', fs=RATE, output='sos')
            under, seed = noise
            hiss = np.fft.rfft(np.random.default_rng(seed).standard_normal(len(y)))
            hiss = signal.sosfilt(small, np.fft.irfft(hiss / np.sqrt(np.maximum(np.arange(len(hiss)), 1)), len(y)))
            y = signal.sosfilt(small, y)
            y = y + hiss * np.sqrt((signal.sosfilt(small, x) ** 2).mean() / (hiss ** 2).mean()) * 10 ** (-under / 20)
        y = signal.resample_poly(y, 2, 3)
        out = self.model.run(None, {self.model.get_inputs()[0].name: ((y - y.mean()) / np.sqrt(y.var() + 1e-7))[None].astype(np.float32)})[0][0]
        p = np.exp(out - out.max(1, keepdims=True))
        p /= p.sum(1, keepdims=True)
        return np.log(np.stack([p[:, self.nothing]] + [p[:, m].sum(1) for m in self.members], 1) + 1e-12)

    def ways(self, c, said, best=False):
        """The log likelihood of each of the ways to say it: all there are through it, or the best one, and then which that is as well."""
        size = np.array([2 * len(s) + 1 for s in said])
        at = np.zeros((len(said), size.max()), int)
        for row, s in zip(at, said): row[1:2 * len(s):2] = [self.known[x] for x in s]
        a, came = np.full(at.shape, -np.inf), []
        a[:, 0], a[:, 1] = c[0, 0], c[0, at[:, 1]]
        skips = np.zeros(at.shape, bool)
        skips[:, 2:] = (at[:, 2:] != 0) & (at[:, 2:] != at[:, :-2])
        for heard in c[1:]:
            one, two = np.full(at.shape, -np.inf), np.full(at.shape, -np.inf)
            one[:, 1:], two[:, 2:] = a[:, :-1], a[:, :-2]
            two[~skips] = -np.inf
            from_ = np.stack([a, one, two])
            if best: came.append(from_.argmax(0))
            a = (from_.max(0) if best else np.logaddexp.reduce(from_)) + heard[at]
        rows = np.arange(len(said))
        ends = np.stack([a[rows, size - 1], a[rows, size - 2]])
        if not best: return np.logaddexp(*ends)
        i = int(ends.max(0).argmax())
        s = size[i] - 1 - int(ends[:, i].argmax())
        way = [s]
        for step in reversed(came):
            s -= step[i, s]
            way.append(s)
        return ends.max(0)[i], i, np.array(way[::-1])

    def place(self, x, text):
        """By how much what is meant is less likely than what is heard, for every 20 ms; and where the name of the key begins and ends, in s."""
        before, name, after = around(text)
        c = self.hears(x)
        said = list(itertools.product(sounds(before), NAMES[name] if name else [''], sounds(after)))
        like, i, way = self.ways(c, [''.join(s) for s in said], best=True)
        # A sound is heard in the middle of it. Two words meet half way between the last sound of the one and the first of the other.
        heard = [(np.nonzero(way == 2 * j + 1)[0].mean() + .5) * .02 + .0025 - ROOM for j in range(sum(map(len, said[i])))]
        first, last = len(said[i][0]), len(said[i][0]) + len(said[i][1])
        return ((c.max(1).sum() - like) / len(c), max(0., (heard[first - 1] + heard[first]) / 2) if name and before else 0.,
                (heard[last - 1] + heard[last]) / 2 if name and after else len(x) / RATE)

    def sure(self, x, text, noises):
        """By how much the name of the key in it is likelier than the likeliest other, in each of the noises."""
        before, name, after = around(text)
        said, whose = zip(*((''.join(s), n) for n in NAMES if (' ' in n) == (' ' in name) for s in itertools.product(sounds(before), NAMES[n], sounds(after))))
        found = []
        for noise in noises:
            best = {}
            for like, n in zip(self.ways(self.hears(x, noise), said), whose): best[n] = max(like, best.get(n, -np.inf))
            found.append(best.pop(name) - max(best.values()))
        return np.array(found)


# --- Judging and finishing.

def creak(x):
    """The per cent of it that creaks, and how high it is, in Hz: as SpeechTest measures them."""
    low = np.convolve(np.convolve(x, np.ones(8) / 8, 'same'), np.ones(8) / 8, 'same')[::3]
    low = low - np.convolve(low, np.ones(134) / 134, 'same')
    y, moved = np.pad(low, 200), np.diff(x, prepend=0)
    n = len(low) // 40
    db, alike, period, breath = np.zeros((4, n))
    for i in range(n):
        t = 200 + 40 * i
        db[i] = 10 * np.log10((y[t - 40:t + 40] ** 2).mean() + 1e-12)
        like = np.zeros(161)
        for p in range(19, 161):
            a, b = y[t - p:t], y[t:t + p]
            both = (a @ a) * (b @ b)
            like[p] = a @ b / both ** .5 if both > 1e-18 else 0
        alike[i], period[i] = like.max(), np.argmax(like >= .97 * like.max())
        here = slice(max(0, i * 120 - 120), i * 120 + 120)
        breath[i] = (moved[here] ** 2).sum() / max(1e-12, (x[here] ** 2).sum())
    db -= db.max()
    clearly = period[(alike > .9) & (db > -12)]
    usual = np.median(clearly) if len(clearly) else np.nan
    bad = ((alike < .86) | (period > 1.5 * usual) | (period < usual / 1.6)) & (alike > .55) & (breath < .5) & (db > -26)
    bad[:np.argmax(db > -6)] = False
    return 5 * (10 ** (db / 20) * bad).sum() / (len(x) / RATE * 1000) * 100, 8000 / usual


def loud(x):
    db, _ = steps(x, 20)
    return 10 * np.log10((10 ** (db[db > db.max() - 15] / 10)).mean())


# By how many dB the consonant of a name is lifted, and its treble on top of that, and for how many ms into the vowel. None: what comes after the vowel is.
LIFTS = {'c': (5, 5, 45), 'd': (5.5, 8, 45), 'e': (3.5, 3.5, 50), 'f': (7, 7, None), 'g': (5, 5, 45), 'a': (0, 0, 0), 'b': (5.5, 8, 45)}


def over(x, a, b):
    """1 from a to b, and sliding there and back within 20 ms."""
    slide = int(.02 * RATE)
    how = np.zeros(len(x))
    how[a:b] = 1
    before = min(a, slide)
    how[a - before:a] = np.linspace(0, 1, before)
    how[b:b + slide] = np.linspace(1, 0, slide)[:len(x) - b]
    return how


def clear(x, name, begins, ends):
    """The name of the key as loud as what goes before it, and its consonant louder and brighter."""
    begins, ends = int(begins * RATE), min(len(x), int(ends * RATE))
    y = x
    if begins > .1 * RATE:
        more = np.clip(loud(x[:begins]) - loud(x[begins:ends]) + 1, -3, 8)
        y = y * (1 + over(x, begins, ends) * (10 ** (more / 20) - 1))
    db, treble, ms = LIFTS[name[0]]
    if not db: return y
    # Where a second word follows, the vowel is looked for in the first.
    level, n = steps(y[begins:min(ends, begins + int(.3 * RATE))] if ' ' in name else y[begins:ends])
    vowel = np.nonzero(level > level.max() - 6)[0]
    if ms is None:
        a = begins + (int(vowel[-1]) + 1) * n
        how = over(x, a, min(ends, a + int(.09 * RATE)) if ' ' in name else ends)
    else:
        how = over(x, begins, min(ends, begins + int(vowel[0]) * n + int(ms / 1000 * RATE)))
    y = y * (1 + how * (10 ** (db / 20) - 1))
    return y + signal.sosfilt(signal.butter(1, 2500, 'high', fs=RATE, output='sos'), y) * how * (10 ** (treble / 20) - 1)


def finished(x):
    """At the loudness everything has, nowhere too loud, and without a click at either end."""
    reach = int(.02 * RATE)
    weights = np.hanning(2 * reach + 3)[1:-1]
    for _ in range(3):
        x = x * 10 ** ((LOUDNESS - loud(x)) / 20)
        down = np.pad(ndimage.minimum_filter1d(np.minimum(1, PEAK / np.maximum(np.abs(x), 1e-9)), 2 * reach + 1), reach, 'edge')
        x = x * np.convolve(down, weights / weights.sum(), 'valid')
    a, b = int(.003 * RATE), int(.012 * RATE)
    x[:a] *= np.linspace(0, 1, a)
    x[-b:] *= np.linspace(1, 0, b)
    return x


def ended(x):
    """Without what still rings after the last sound: a player's time runs from the end of a prompt."""
    level, n = steps(x)
    y = x[:(int(np.nonzero(level > level.max() - 38)[0][-1]) + 1) * n + int(.02 * RATE)].copy()
    slide = int(.02 * RATE)
    y[-slide:] *= np.linspace(1, 0, slide)
    return y


NOISES = [(15, 1), (10, 2), (6, 3)]  # so many dB under the voice, and which noise


CREAKS = {'female': 2.5, 'male': 6.}  # per cent: the deeper voice has more of it by nature


class Take:
    def __init__(self, text, x):
        name = around(text)[1]
        self.missed, begins, ends = ears.place(x, text)
        self.x = finished(clear(x, name, begins, ends) if name else x)
        self.ms = len(x) / RATE * 1000
        self.sure = ears.sure(self.x, text, NOISES) if name else np.full(1, 9.)
        self.creaks, self.pitch = creak(self.x)

    def worth(self, usual):
        """How good it is, where the voice is usually so high."""
        off = np.nan_to_num(abs(12 * np.log2(self.pitch / usual)), nan=12.)
        return self.sure.mean() + .5 * self.sure.min() - .4 * self.creaks - .004 * self.ms - max(0, off - 2) - 20 * max(0, self.missed - .05)

    def good(self, voice):
        return self.missed < .1 and self.sure.mean() > .8 and self.sure.min() > -.8 and self.creaks < CREAKS[voice]


def listen(folder):
    global ears
    ears = Ears(folder)


def main():
    asked = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    asked.add_argument('voice', choices=VOICES)
    asked.add_argument('takes_dir')
    asked.add_argument('ears_dir')
    asked.add_argument('--takes', type=int, default=2, help='of everything')
    asked.add_argument('--more', type=int, default=4, help='of what has no good take yet, at most')
    asked.add_argument('--out', default=os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'voice'))
    asked = asked.parse_args()
    os.makedirs(asked.takes_dir, exist_ok=True)
    texts, takes, best = [*quick(), *held(), *CALM], {}, {}
    with Pool(initializer=listen, initargs=(asked.ears_dir,)) as judges:
        for number in range(1, asked.takes + asked.more + 1):
            again = texts if number <= asked.takes else [t for t in texts if not all(best[half].good(asked.voice) for half in halves(t))]
            new = list(recorded(asked.voice, asked.takes_dir, number, again))
            for (text, _), take in zip(new, judges.starmap(Take, new, 4)): takes.setdefault(text, []).append(take)
            usual = np.nanmedian([t.pitch for some in takes.values() for t in some])
            best = {text: max(some, key=lambda t: t.worth(usual)) for text, some in takes.items()}
            print('take %d of %d: %d of %d are good' % (number, len(again), sum(t.good(asked.voice) for t in best.values()), len(best)), flush=True)
    listed, packed = [str(RATE)], b''
    for text, take in best.items():
        x = ended(take.x)
        listed.append('%s\t%d\t%d' % (text, len(packed), len(x)))
        packed += make_sounds.pack(x, QUIETER)
        print('%-40s %4.0f ms, name told by %4.1f, at worst %4.1f, %3.1f%% creaks, %3.0f Hz%s' % (
            text, len(x) / RATE * 1000, take.sure.mean(), take.sure.min(), take.creaks, take.pitch, '' if take.good(asked.voice) else '  <- not good'))
    os.makedirs(asked.out, exist_ok=True)
    with open(os.path.join(asked.out, asked.voice + '.bin'), 'wb') as f: f.write(packed)
    with open(os.path.join(asked.out, asked.voice + '.txt'), 'w') as f: f.write('\n'.join(listed) + '\n')
    print('%d phrases, %.0f s, %.1f MB' % (len(best), sum(int(l.split('\t')[2]) for l in listed[1:]) / RATE, len(packed) / 1e6))


if __name__ == '__main__':
    main()
