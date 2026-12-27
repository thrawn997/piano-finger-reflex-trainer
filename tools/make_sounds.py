#!/usr/bin/env python3
"""Makes the instruments the app plays: for each a list and a packed recording, in app/src/main/assets/sound.

    python3 tools/make_sounds.py piano PIANO_DIR
    python3 tools/make_sounds.py piano-soft SOFT_DIR
    python3 tools/make_sounds.py celesta SOUNDFONT.sf2
    python3 tools/make_sounds.py band SOUNDFONT.sf2

PIANO_DIR and SOFT_DIR each hold a layer of the Salamander Grand Piano V3, a Yamaha C5 recorded by Alexander Holm (CC BY 3.0):
the tenth of its sixteen, neither soft nor hard, and the sixth, for what is played under a tune. They are the folders "audio"
of the npm packages @audio-samples/piano-velocity10 and @audio-samples/piano-velocity6.
SOUNDFONT is MuseScore_General_Full.sf2 (MIT), from the Debian package musescore-general-soundfont-lossless. The band is a
bass, an electric piano with its tines, a harp, strings and a drum kit played with brushes. Needs numpy, scipy and soundfile.

The first line of a list says how many samples make a second. Then there is a line for each recording: the key it is of,
the lowest and the highest key it is played for, by how many hundredths of a semitone it is played higher, how many dB
louder, how many samples it has, where the part begins that is played over and over (-1: none), how fast that dies away,
in dB a second, and where in the packed file it begins. Instrument.java reads them.
"""
import argparse, os, re, struct
import numpy as np
from scipy import ndimage, signal

RATE = 32000

# --- Packing: a block is foretold from the samples before it, and what that missed is written in as few bits as it takes.

BLOCK, PART, ORDER, WORD = 1024, 256, 16, 14
QUIETER = 62.  # dB: so far under the sound around it is the noise that rounding adds


class Bits:
    def __init__(self):
        self.values, self.sizes = [], []

    def put(self, values, sizes):
        values = np.atleast_1d(np.asarray(values, np.int64))
        self.values.append(values)
        self.sizes.append(np.broadcast_to(np.asarray(sizes, np.int64), values.shape))

    def bytes(self):
        v, n = np.concatenate(self.values), np.concatenate(self.sizes)
        end = int(n.sum())
        out, at = np.zeros((end + 7) // 8 * 8, np.uint8), np.cumsum(n) - n
        for bit in range(int(n.max())):
            q = n > bit
            out[at[q] + n[q] - 1 - bit] = v[q] >> bit & 1
        return np.packbits(out).tobytes()


def foretell(r, samples, window, shift):
    """What to take of each of the samples before one, for a sound with the autocorrelation r: as many as pay for themselves."""
    a, left, found = np.zeros(ORDER + 1), r[0], None
    for order in range(ORDER + 1):
        if order:
            k = -(r[order] + a[1:order] @ r[order - 1:0:-1]) / left
            a[1:order] += k * a[order - 1:0:-1].copy()
            a[order] = k
            left *= 1 - k * k
        cost = samples / 2 * np.log2(max(left / window * 2.7 / 4. ** shift, .08)) + order * WORD
        if found is None or cost < found[0]: found = cost, -a[1:order + 1].copy()
    return found[1]


def pack(x, quieter=QUIETER):
    x = np.asarray(x, np.float64) * 32768
    full, bits = np.zeros(len(x) + ORDER, np.int64), Bits()
    for at in range(0, len(x), BLOCK):
        b, here = x[at:at + BLOCK], ORDER + at
        quiet = min(np.sqrt((b[i:i + PART] ** 2).mean()) for i in range(0, len(b), PART))
        shift = int(np.clip(np.log2(max(quiet * 10 ** (-quieter / 20) * 12 ** .5, 1)), 0, 15))
        q = np.clip(np.round(b / 2 ** shift), -(32768 >> shift), 32767 >> shift).astype(np.int64)
        full[here:here + len(b)] = q << shift
        f = full[max(ORDER, here - PART):here + len(b)]
        f = f * np.hanning(len(f) + 2)[1:-1]
        r = np.array([f[i:] @ f[:len(f) - i] if i < len(f) else 0. for i in range(ORDER + 1)])
        r[0] += len(f) * 4. ** shift / 30 + 1e-6
        take = foretell(r, len(b), len(f), shift)
        scale = 0 if not len(take) else int(np.clip(np.log2((2 ** (WORD - 1) - 1) / np.abs(take).max()), 0, 15))
        take = np.round(take * 2 ** scale).astype(np.int64)
        said = np.zeros(len(b), np.int64)
        for j in range(len(take)): said += take[j] * full[here - 1 - j:here - 1 - j + len(b)]
        missed = q - (said + (1 << scale + shift >> 1) >> scale + shift)
        bits.put([shift, len(take), scale], [4, 5, 4])
        if len(take): bits.put(take & 2 ** WORD - 1, WORD)
        z = np.where(missed >= 0, 2 * missed, -2 * missed - 1)
        for i in range(0, len(b), PART):
            y = z[i:i + PART]
            k = min(range(16), key=lambda k: int((y >> k).sum()) + len(y) * k)
            bits.put(k, 4)
            # As many noughts as 2^k goes into it, a one, and what is left over in k bits.
            v, n = np.empty(2 * len(y), np.int64), np.empty(2 * len(y), np.int64)
            v[0::2], n[0::2], v[1::2], n[1::2] = 1, (y >> k) + 1, y & (1 << k) - 1, k
            bits.put(v, n)
    return bits.bytes()


# --- Measuring.

def db(x):
    return 20 * np.log10(np.sqrt((np.asarray(x) ** 2).mean()) + 1e-12)


def shaped(x, rate, kind, f, q, gain=0.):
    """With what is over f louder by so many dB, or what is around it, or without what is under it."""
    a, w = 10 ** (gain / 40), 2 * np.pi * f / rate
    s, c = np.sin(w) / (2 * q), np.cos(w)
    t = 2 * a ** .5 * s
    up, down = {
        'over': ([a * (a + 1 + (a - 1) * c + t), -2 * a * (a - 1 + (a + 1) * c), a * (a + 1 + (a - 1) * c - t)],
                 [a + 1 - (a - 1) * c + t, 2 * (a - 1 - (a + 1) * c), a + 1 - (a - 1) * c - t]),
        'around': ([1 + s * a, -2 * c, 1 - s * a], [1 + s / a, -2 * c, 1 - s / a]),
        'without': ([(1 + c) / 2, -1 - c, (1 + c) / 2], [1 + s, -2 * c, 1 - s]),
    }[kind]
    return signal.lfilter(np.array(up) / down[0], np.array(down) / down[0], x)


def loudness(x, rate):
    """How loud it is to the ear: by the filter broadcasters use (ITU-R BS.1770), in dB."""
    return db(shaped(shaped(x, rate, 'over', 1500., .707, 4.), rate, 'without', 38., .5))


def tuning(x, rate, key, bar=False):
    """By how many hundredths of a semitone it is off, judged by the partials that stand out. Strings are stiff: the n-th is a little over n times the first. A bar of metal has only the first."""
    f0, long = 440 * 2 ** ((key - 69) / 12), min(len(x) - int(.12 * rate), int((1.6 if key < 60 else .8) * rate))
    n = 1 << 19
    s, step = np.abs(np.fft.rfft(x[int(.12 * rate):][:long] * np.hanning(long), n)), rate / n
    # What the ear goes by: the first partial in the treble, the second in the middle, and higher ones in the bass.
    by = 1 if key >= 66 else 2 if key >= 48 else 3
    stiff, found = 0., []
    for h in range(1, 9):
        f = h * f0 * (1 + stiff * h * h)
        if f > min(6000, rate * .45): break
        a, b = int(f * 2 ** (-.45 / 12) / step), int(f * 2 ** (.45 / 12) / step)
        i = a + int(np.argmax(s[a:b]))
        l, m, r = np.log(s[i - 1:i + 2])
        found.append((h, 1200 * np.log2((i + (l - r) / (2 * (l - 2 * m + r))) * step / (h * f0)), s[i]))
        if bar: return found[0][1]
        if len(found) > 2:
            hh, off, loud = np.array(found).T
            fit = np.polyfit(hh ** 2, off, 1, w=(loud / loud.max()) ** .5)
            stiff = float(np.clip(fit[0] / 1731, 0, .01))
    if len(found) < 3: return found[0][1]
    return float(np.polyval(fit, min(by, len(found)) ** 2))


# --- The grand piano.

def grand(folder):
    import soundfile
    names = {'C': 0, 'D#': 3, 'F#': 6, 'A': 9}
    files = {}
    for name in os.listdir(folder):
        m = re.match(r'([A-G]#?)(\d)v\d+\.\w+$', name)
        if m: files[12 * (int(m[2]) + 1) + names[m[1]]] = os.path.join(folder, name)
    keys = [24, 30] + list(range(36, 97, 3)) + [102]
    notes = {}
    for key in keys:
        x, rate = soundfile.read(files[key], always_2d=True)
        x = signal.resample_poly(one(x, rate, key), RATE, rate, window=('kaiser', 9.))
        # Well below the note there is only the room and the frame of the piano.
        low = signal.butter(2, .4 * 440 * 2 ** ((key - 69) / 12), 'high', fs=RATE, output='sos')
        notes[key] = shaped(struck(signal.sosfilt(low, x)), RATE, 'around', 280., .5, WARM)
    k = np.array(keys, float)
    off = np.array([tuning(notes[key], RATE, key) for key in keys])
    # It stays stretched as pianos are, by half of what this one is: it is heard with a keyboard and a band that are not.
    curve = np.polyval(np.polyfit(k - 69, off, 3, w=1 / (1 + np.abs(k - 60) / 12)), k - 69)
    tune = curve / 2 - np.interp(69, k, curve) / 2 - off
    level = np.array([loudness(notes[key][:int(.5 * RATE)], RATE) for key in keys])
    even = np.polyval(np.polyfit(k, level, 2), k)
    out = []
    for i, key in enumerate(keys):
        x = notes[key]
        steps = [db(x[a:a + RATE // 10]) for a in range(0, len(x) - RATE // 10, RATE // 10)]
        gone = next((n for n, v in enumerate(steps) if v < max(steps[:3]) - 40), len(steps)) / 10
        long = int(min(6.5, gone + .4, len(x) / RATE) * RATE)
        x = x[:long] * np.concatenate([np.ones(long - long * 2 // 5), np.cos(np.linspace(0, np.pi / 2, long * 2 // 5)) ** 2])
        gain = LOUD - np.interp(60, k, even) + even[i] - level[i]
        x = tamed(x, MOST / 10 ** (gain / 20), key)
        peak = np.abs(x).max()
        gain += level[i] - loudness(x[:int(.5 * RATE)], RATE) + 20 * np.log10(peak / .95)
        out.append(dict(key=key, tune=tune[i], gain=gain, x=x * .95 / peak, loop=-1, dies=0., said='off %.1f, level %.1f of %.1f' % (off[i], level[i], even[i])))
    return spread(out)


# dB, of the first half second of middle C. With it a song is as loud, all in all, as when its notes were made of sines, which all rang on.
LOUD = -18.5
# dB, of what makes a piano full and small speakers still have.
WARM = 3.
# As high as the hammer may swing: higher, and whole chords would be turned down for it.
MOST = .4


def struck(x):
    """From where the hammer meets the string. Before that there is the key going down, which only makes it late."""
    ms = RATE // 1000
    steps = np.array([db(x[a:a + ms]) for a in range(0, 100 * ms, ms // 4)])
    first, there = (int(np.argmax(steps > steps.max() - under)) * (ms // 4) for under in (22, 10))
    start = max(0, first - ms, there - 4 * ms)
    x = x[start:].copy()
    x[:2 * ms] *= np.sin(np.linspace(0, np.pi / 2, 2 * ms)) ** 2
    return x


def tamed(x, most, key):
    """With nothing in it higher than this: around what is, all but the ring of the hammer is turned down for a few hundredths of a second."""
    split = max(1000, 1.5 * 440 * 2 ** ((key - 69) / 12))
    low = signal.sosfiltfilt(signal.butter(2, split, fs=RATE, output='sos'), x)
    reach = RATE // 100
    turn = np.clip((most - np.abs(x - low)) / np.maximum(np.abs(low), 1e-9), .5, 1)
    turn = np.pad(ndimage.minimum_filter1d(turn, 2 * reach + 1), reach, 'edge')
    window = np.hanning(2 * reach + 3)[1:-1]
    return x - low + low * np.convolve(turn, window / window.sum(), 'valid')


def one(x, rate, key):
    """
    One channel of two. In a room each microphone misses other partials, and added up some are gone altogether. So it is the one
    that has the hammer clearer, with every partial made as strong as both have it on average, by a filter that rings on but never
    sounds before: what is heard ahead of the hammer makes a synthesizer of a piano.
    """
    lead = max((0, 1), key=lambda c: strike(x[:, c], rate))
    long, n, f0 = min(len(x), int(2.5 * rate)), 1 << 18, 440 * 2 ** ((key - 69) / 12)
    power, step = [np.abs(np.fft.rfft(x[:long, c] * np.hanning(2 * long)[long:], n)) ** 2 for c in (0, 1)], rate / n
    at, gain = [], []
    for h in range(1, 200):
        f = h * f0 * (1 + .0003 * h * h) ** .5
        if f > 9000: break
        near = slice(int((f - .45 * f0) / step), int((f + .45 * f0) / step))
        at.append(f)
        gain.append(10 * np.log10((power[0][near].sum() + power[1][near].sum()) / 2 / power[lead][near].sum()))
    f = np.arange((1 << 15) + 1) * rate / (1 << 16)
    return signal.fftconvolve(x[:, lead], after(10 ** (np.interp(f, at + [12000], [*np.clip(gain, -6, 12), 0]) / 20)))[:len(x)]


def after(gain):
    """The filter with this gain from 0 to half the rate that has the most of it at once and nothing before."""
    n = 2 * (len(gain) - 1)
    c = np.fft.irfft(np.log(gain), n)
    c[1:n // 2] *= 2
    c[n // 2 + 1:] = 0
    h = np.fft.irfft(np.exp(np.fft.rfft(c, n)), n)[:n // 4]
    return h * np.concatenate([np.ones(n // 8), np.cos(np.linspace(0, np.pi / 2, n // 8)) ** 2])


def strike(x, rate):
    """How clear the hammer is: its first 10 ms against what sounds a little later, above 1 kHz, in dB."""
    x = signal.sosfiltfilt(signal.butter(4, 1000, 'high', fs=rate, output='sos'), x[:rate])
    loud = np.sqrt(np.convolve(x ** 2, np.ones(rate // 1000), 'same'))
    top = int(np.argmax(loud[:rate * 3 // 10]))
    start = int(np.flatnonzero(loud[:top + 1] >= .1 * loud[top])[0])
    return db(x[start:start + rate // 100]) - db(x[start + rate // 10:start + rate * 3 // 10])


def spread(takes):
    """Each is played for the keys nearest to its own."""
    takes.sort(key=lambda n: n['key'])
    for i, n in enumerate(takes):
        n['low'] = 0 if i == 0 else (takes[i - 1]['key'] + n['key']) // 2 + 1
        n['high'] = 127 if i == len(takes) - 1 else (n['key'] + takes[i + 1]['key']) // 2
    return takes


# --- Instruments of a SoundFont.

class Font:
    """The recordings in a SoundFont, by their names."""
    def __init__(self, path):
        self.file, self.takes = open(path, 'rb'), {}
        chunks, end = {}, os.path.getsize(path)
        self.file.seek(12)
        while self.file.tell() < end:
            kind, size = struct.unpack('<4sI', self.file.read(8))
            if kind == b'LIST': self.file.seek(4, 1); continue
            chunks[kind] = self.file.tell(), size
            self.file.seek(size + (size & 1), 1)
        self.sound = chunks[b'smpl'][0]
        self.file.seek(chunks[b'shdr'][0])
        for name, *rest in struct.iter_unpack('<20sIIIIIBbHH', self.file.read(chunks[b'shdr'][1])):
            self.takes[name.split(b'\0')[0].decode('latin1')] = rest

    def take(self, name):
        """Its samples, where the part begins and ends that is played over and over, and how many there are to a second."""
        first, last, loop, end, rate = self.takes[name][:5]
        self.file.seek(self.sound + 2 * first)
        return np.frombuffer(self.file.read(2 * (last - first)), '<i2') / 32768, loop - first, end - first, rate


def looped(font, name, key, dies):
    """A recording with a part that is played over and over. For that to be a whole number of samples it is given a rate of its own."""
    x, loop, end, rate = font.take(name)
    long = end - loop
    own = max(1, round(long * RATE / rate)) / long * rate
    # Played on past its end a few times, so that nothing of the edge is heard in it.
    x = np.concatenate([x[:end]] + [x[loop:end]] * (2 + int(.02 * rate / long)))
    n = int(len(x) * own / rate) - 64
    grid = np.arange(n) * rate / own
    if own < rate: x = signal.sosfiltfilt(signal.cheby2(8, 60, own / rate, output='sos'), x)
    x = np.interp(grid, np.arange(len(x) * 8) / 8, signal.resample_poly(x, 8, 1))
    start = int(np.ceil(loop * own / rate)) + 1
    x = x[:start + round(long * own / rate)]
    return dict(key=key, x=x, loop=start, dies=dies)


def heard(n, seconds):
    """What an ear gets of the beginning of it, with the part that comes over and over."""
    x, loop = n['x'], n['x'][n['loop']:]
    out = np.concatenate([x] + [loop] * (int(seconds * RATE / len(loop)) + 1))[:int(seconds * RATE)]
    return out * 10 ** (-n['dies'] / 20 * np.arange(len(out)) / RATE)


def struck_or_plucked(font, name, takes, loud, key, bar=False, made=lambda x: x):
    """An instrument whose notes die away: each recording looped once its attack is over, in tune, and as loud as its neighbours have it. How many seconds it takes to die is as the SoundFont has it. The first half second of [key] is so [loud], in dB."""
    out = [looped(font, name + ' ' + of, at, 100 / seconds) for of, at, seconds in takes]
    for n in out: n['x'] = made(n['x'])
    keys = np.array([n['key'] for n in out], float)
    level = np.array([loudness(heard(n, .5), RATE) for n in out])
    even = np.polyval(np.polyfit(keys, level, 1), keys)
    for n, l, e in zip(out, level, even):
        off, peak = tuning(heard(n, 1.2), RATE, n['key'], bar), np.abs(n['x']).max()
        n.update(tune=-off, gain=e - l + 20 * np.log10(peak / .95) + loud - np.interp(key, keys, even), x=n['x'] * .95 / peak,
                 said='off %.1f, level %.1f of %.1f' % (off, l, e))
    return spread(out)


def celesta(font):
    return struck_or_plucked(font, 'Celesta', (('F#3', 54, 6.), ('C4', 60, 5.5), ('F#4', 66, 5.), ('C5', 72, 4.6), ('F#5', 78, 4.), ('C6', 84, 3.5),
        ('F#6', 90, 3.), ('C7', 96, 2.5)), -24., 84, bar=True)


# --- The band.

def bass(font):
    """From speakers as small as those of the glasses little is heard of what is lower than 300 Hz, and the ear makes up a low note from its higher partials: there is more of these than a bass has."""
    def made(x):
        peak = np.abs(x).max()
        x = peak * (np.tanh(3.5 * x / peak + .45) - np.tanh(.45))
        return signal.sosfilt(signal.butter(2, 45, 'high', fs=RATE, output='sos'), shaped(x, RATE, 'over', 350., .5 ** .5, 10.))
    return struck_or_plucked(font, 'Acoustic Bass', (('E2', 28, 29.), ('C3', 36, 22.), ('F3', 41, 17.), ('A#3', 46, 13.5), ('F#4', 54, 9.8)), -23., 41, made=made)


def tines(font):
    return struck_or_plucked(font, 'Rhodes', (('C4', 48, 19.5), ('G4', 55, 15.), ('C5', 60, 14.), ('G5', 67, 13.2), ('C6', 72, 12.), ('G6', 79, 10.7)), -28.5, 60)


def harp(font):
    return struck_or_plucked(font, 'Harp', (('F#3', 54, 10.2), ('C#4', 61, 9.), ('G#4', 68, 8.), ('C#5', 73, 7.), ('F#5', 78, 6.5), ('B5', 83, 6.)), -28.5, 68)


def strings(font):
    """Many players hold one note, and there is no saying where it began: a stretch of it whose end is faded into its beginning, all of it as loud."""
    out, long, fade = [], int(2.6 * RATE), int(.7 * RATE)
    for name, key in (('Celli_B1', 47), ('Celli_F2', 53), ('Violas_B2', 59), ('Violins_F#3', 66), ('Violins_C4', 72), ('Violins_G4', 79)):
        l, r = font.take(name + '_v1L'), font.take(name + '_v1R')
        n, rate = min(len(l[0]), len(r[0])), l[3]
        x = signal.resample_poly(one(np.stack([l[0][:n], r[0][:n]], 1), rate, key), RATE, rate, window=('kaiser', 9.))
        x = signal.sosfilt(signal.butter(2, .6 * 440 * 2 ** ((key - 69) / 12), 'high', fs=RATE, output='sos'), x)
        level = np.sqrt(signal.fftconvolve(x ** 2, np.hanning(RATE // 2) / np.hanning(RATE // 2).sum(), 'same'))
        x = (x / level)[len(x) - long - fade - RATE // 4:][:long + fade]
        in_, over = np.sin(np.linspace(0, np.pi / 2, fade)), np.cos(np.linspace(0, np.pi / 2, fade))
        x = np.concatenate([x[:fade] * in_ + x[long:] * over, x[fade:long]])
        off, peak = tuning(np.tile(x, 2), RATE, key), np.abs(x).max()
        out.append(dict(key=key, x=x * .95 / peak, loop=0, dies=0., tune=-off, gain=20 * np.log10(peak / .95) - 30.5 - loudness(x, RATE), said='off %.1f' % off))
    return spread(out)


def kit(font):
    """Each of its sounds has a key of its own, as in General MIDI, and is as loud, in dB, as it has to be under the others."""
    out = []
    for name, key, seconds, loud in (('Std Kick 7', 36, .38, -23.5), ('Rim Tap', 37, .5, -30.5), ('Brush Snr 1', 38, .34, -29.5), ('Brush Snr 2', 39, .59, -28.5),
                                     ('Brush Swirl', 40, .6, -32.5), ('Low Flr Studio', 41, .9, -26.5), ('Hi-Hat Foot', 44, .3, -34.5),
                                     ('Ride1', 51, 1.8, -34.5), ('Low Tumba', 64, .5, -28.5), ('Triangle', 81, 1.6, -36.5), ('Small Shaker', 82, .6, -35.5), ('Sleigh Bells', 83, 1.2, -35.5)):
        x, _, _, rate = font.take(name)
        x = signal.resample_poly(x, RATE, rate, window=('kaiser', 9.))[:int(seconds * RATE)]
        x[-len(x) // 4:] *= np.cos(np.linspace(0, np.pi / 2, len(x[-len(x) // 4:]))) ** 2
        peak = np.abs(x).max()
        out.append(dict(key=key, low=key, high=key, x=x * .95 / peak, loop=-1, dies=0., tune=0., gain=20 * np.log10(peak / .95) + loud - loudness(x[:RATE // 4], RATE), said=name))
    return out


def write(folder, name, notes):
    os.makedirs(folder, exist_ok=True)
    lines, packed = [str(RATE)], b''
    for n in notes:
        data = pack(n['x'])
        lines.append('%d\t%d\t%d\t%.1f\t%.1f\t%d\t%d\t%.1f\t%d' % (n['key'], n['low'], n['high'], n['tune'], n['gain'], len(n['x']), n['loop'], n['dies'], len(packed)))
        print('%-58s %5.2f s, %.2f bits a sample. %s' % (lines[-1].expandtabs(6), len(n['x']) / RATE, len(data) * 8 / len(n['x']), n.get('said', '')))
        packed += data
    with open(os.path.join(folder, name + '.txt'), 'w') as f: f.write('\n'.join(lines) + '\n')
    with open(os.path.join(folder, name + '.bin'), 'wb') as f: f.write(packed)
    print('%s: %d recordings, %.0f s, %.2f MB' % (name, len(notes), sum(len(n['x']) for n in notes) / RATE, len(packed) / 1e6))


if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    p.add_argument('instrument', choices=['piano', 'piano-soft', 'celesta', 'band'])
    p.add_argument('source')
    p.add_argument('--out', default=os.path.join(os.path.dirname(os.path.abspath(__file__)), '../app/src/main/assets/sound'))
    args = p.parse_args()
    if args.instrument.startswith('piano'):
        write(args.out, args.instrument, grand(args.source))
    else:
        font = Font(args.source)
        for made in [celesta] if args.instrument == 'celesta' else [bass, tines, harp, strings, kit]:
            write(args.out, made.__name__, made(font))
