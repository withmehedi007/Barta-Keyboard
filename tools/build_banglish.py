#!/usr/bin/env python3
"""
Builds app/src/main/assets/words_banglish.txt: common Bangla words the way people type them with
English letters ("কেমন" -> kemon), for suggestions on the English page.

It is made from the words of words_bn.txt by the rules below, plus a hand-written list of words the
rules get wrong. The order comes from the film subtitles alone (tools/data/bn_full.txt, downloaded by
build_wordlists.py): spoken words first, not Wikipedia's. One line per Bangla word, most frequent
first; a line holds its spellings, the most usual one first ("kichu kisu"). Nobody's own messages
were used.

Run on the PC:  python tools/build_banglish.py
"""
import collections
import datetime
import os

from build_wordlists import DATA, keep_bn, normalize

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
WORDS = 12_000
SPELLINGS = 6

NUKTA, HASANTA = "\u09bc", "\u09cd"
RRA, RHA, YYA = "\ue000", "\ue001", "\ue002"  # ড় ঢ় য় as one character while working

CONSONANTS = {
    "ক": "k", "খ": "kh", "গ": "g", "ঘ": "gh", "ঙ": "ng", "চ": "ch", "ছ": "ch", "জ": "j", "ঝ": "jh", "ঞ": "n",
    "ট": "t", "ঠ": "th", "ড": "d", "ঢ": "dh", "ণ": "n", "ত": "t", "থ": "th", "দ": "d", "ধ": "dh", "ন": "n",
    "প": "p", "ফ": "f", "ব": "b", "ভ": "bh", "ম": "m", "য": "j", "র": "r", "ল": "l", "শ": "sh", "ষ": "sh",
    "স": "s", "হ": "h", RRA: "r", RHA: "rh", YYA: "y", "ৎ": "t", "ং": "ng",
}
SIGNS = {"া": "a", "ি": "i", "ী": "i", "ু": "u", "ূ": "u", "ৃ": "ri", "ে": "e", "ৈ": "oi", "ো": "o", "ৌ": "ou"}
VOWELS = {"অ": "o", "আ": "a", "ই": "i", "ঈ": "i", "উ": "u", "ঊ": "u", "ঋ": "ri", "এ": "e", "ঐ": "oi", "ও": "o", "ঔ": "ou"}
SILENT = "ঃঁ\u200c\u200d"

# Other ways to write the same sounds, tried one after the other after the first spelling.
STYLES = [
    {},
    {"ছ": "s"},
    {"স": "sh"},
    {"শ": "s", "ষ": "s"},
    {"ছ": "s", "শ": "s", "ষ": "s"},
    {"schwa": True},
    {"ভ": "v"},
    {"য": "z", "জ": "z"},
    {"ফ": "ph"},
]

# Words said another way than they are written, or with a well-known spelling of their own.
KNOWN = {
    "ছিল": "chilo silo", "ছিলো": "chilo silo", "কেন": "keno", "যেন": "jeno", "কত": "koto", "যত": "joto", "এত": "eto",
    "তত": "toto", "মত": "moto", "মতো": "moto", "ভাল": "bhalo valo", "ভালো": "bhalo valo", "বড়": "boro", "ছোট": "choto",
    "গেল": "gelo", "হল": "holo", "হলো": "holo", "এল": "elo", "দিল": "dilo", "নিল": "nilo", "করল": "korlo", "বলল": "bollo",
    "করব": "korbo", "যাব": "jabo", "দিব": "dibo", "দেব": "debo", "বলব": "bolbo", "হব": "hobo", "খাব": "khabo", "আসব": "asbo ashbo",
    "আসলে": "asole ashole", "হ্যাঁ": "ha hae hya", "না": "na", "নেই": "nei nai", "নাই": "nai", "হয়েছে": "hoyeche hoyese hoise",
    "হচ্ছে": "hocche hosse hochhe", "যাচ্ছে": "jacche jasse", "করছে": "korche korse", "করছি": "korchi korsi",
    "করেছে": "koreche korese", "করেছি": "korechi koresi", "কিছু": "kichu kisu", "আছে": "ache ase", "আছি": "achi asi",
    "আছেন": "achen asen", "আছো": "acho aso", "আছ": "acho aso", "গেছে": "geche gese", "গেছি": "gechi gesi",
    "ধন্যবাদ": "dhonnobad", "ব্যাপার": "bepar byapar", "ব্যবহার": "bebohar babohar", "ব্যবসা": "bebsa babsa", "ব্যবস্থা": "bebostha",
    "ব্যস্ত": "besto busy", "ব্যথা": "betha", "স্বামী": "shami sami", "স্বপ্ন": "shopno sopno", "আত্মা": "atta", "সন্ধ্যা": "sondha shondha",
    "সন্ধ্যায়": "sondhay shondhay", "বিশ্বাস": "bisshas bissas", "নিশ্চয়": "nischoy nishchoy", "নিশ্চয়ই": "nischoyi", "অবশ্যই": "obosshoi oboshshoi obossoi",
    "টাকা": "taka", "সময়": "somoy shomoy", "সময়ে": "somoye", "বিষয়": "bishoy bisoy", "হয়": "hoy", "নয়": "noy", "ভয়": "bhoy voy",
    "প্রায়": "pray", "কোথায়": "kothay", "এখনও": "ekhono", "এখনো": "ekhono", "কখনও": "kokhono", "কখনো": "kokhono", "আরও": "aro", "আরো": "aro",
    "কারও": "karo", "কোন": "kon kono", "কোনও": "kono", "কোনো": "kono", "সব": "sob shob", "সবাই": "sobai shobai", "সবার": "sobar shobar",
    "সকল": "sokol", "সকালে": "sokale", "দুই": "dui", "আজ": "aj", "আজকে": "ajke", "কাল": "kal", "কালকে": "kalke", "যাই": "jai", "যাওয়া": "jawa jaoa",
    "হওয়া": "howa hoa", "দেওয়া": "deoa dewa", "নেওয়া": "neoa newa", "খাওয়া": "khawa khaoa", "পাওয়া": "pawa paoa", "মেয়ে": "meye", "ছেলে": "chele sele",
    "মাত্র": "matro", "শুধু": "shudhu sudhu", "অথবা": "othoba", "একবার": "ekbar", "গল্প": "golpo", "বন্ধু": "bondhu", "স্কুল": "school", "কলেজ": "college",
    "ফোন": "phone", "মেসেজ": "message", "ভিডিও": "video", "ফেসবুক": "facebook", "অফিস": "office", "নম্বর": "number", "নাম্বার": "number",
    "অ্যাকাউন্ট": "account", "ওকে": "oke ok", "ওর": "or", "তার": "tar", "উনি": "uni", "ওনার": "onar", "ইনশাআল্লাহ": "inshallah", "আলহামদুলিল্লাহ": "alhamdulillah",
    "আল্লাহ": "allah", "সালাম": "salam", "আসসালামু": "assalamu", "আলাইকুম": "alaikum", "মাশাআল্লাহ": "mashallah",
    "এক": "ek", "একদম": "ekdom", "আসল": "asol", "রকম": "rokom", "দরকার": "dorkar", "যদি": "jodi", "তবে": "tobe", "নিজে": "nije", "ব্যাংক": "bank",
}


ALL = set()  # every word of words_bn.txt


def ends_in_o(word: str) -> bool:
    """Is the unwritten o after the last letter said? থাকব -> thakbo, করেছিল -> korechilo, পরিচিত -> porichito."""
    stem, last = word[:-1], word[-1]
    if not stem:
        return False
    if last == "ব":
        return stem + "বে" in ALL and stem + "তে" in ALL
    if last == "ল":
        return stem + "লাম" in ALL or word.endswith("ছিল")
    if last == "ত":
        return stem + "তাম" in ALL or (word.endswith("িত") and len(word) > 4)
    if last == "ছ":
        return stem + "ছি" in ALL
    if last == NUKTA:
        return word[:-2].endswith(("ি", "ী"))  # জাতীয় -> jatiyo
    return last == "হ" and len(word) > 4


def loan_ending(cluster) -> bool:
    """পার্ট, কার্ড, টেস্ট, ডেস্ক: no o at the end, unlike কষ্ট, ধর্ম."""
    return len(cluster) > 1 and (cluster[-1] in "টড" and cluster[-2] in "রনসলকপফ" or cluster[-2:] in (["স", "ক"], ["ল", "ম"]))


def sounds(word: str, style: dict, o_end: bool):
    """The word as (letters, kind) pieces. kind: C consonant, K joined consonants, V vowel, S the unwritten o."""
    out = []
    n = len(word)
    i = 0
    while i < n:
        c = word[i]
        if c in SILENT:
            i += 1
            continue
        if c in VOWELS:
            if c == "ও" and word[i + 1:i + 2] == YYA and word[i + 2:i + 3] in SIGNS:
                out.append(("w", "C"))  # ওয়া: jawa, khawa
                out.append((SIGNS[word[i + 2]], "V"))
                i += 3
                continue
            out.append((VOWELS[c], "V"))
            i += 1
            continue
        if c not in CONSONANTS:
            return None
        # A cluster: consonants joined by hasanta.
        cluster = [c]
        i += 1
        while i + 1 < n and word[i] == HASANTA and word[i + 1] in CONSONANTS:
            cluster.append(word[i + 1])
            i += 2
        if i < n and word[i] == HASANTA:
            i += 1
        letters, a_after = join(cluster, bool(out), style, word[i:i + 1])
        out.append((letters, "C" if len(cluster) == 1 else "K"))
        if i < n and word[i] in SIGNS:
            out.append((a_after or SIGNS[word[i]], "V"))
            i += 1
        elif i < n and word[i] in "ং":
            out.append(("o", "V"))
        elif c not in "ৎং" and any(x not in SILENT for x in word[i:]):
            out.append(("o", "S" if len(cluster) == 1 else "V"))
        elif o_end if len(cluster) == 1 else not loan_ending(cluster):
            out.append(("o", "V"))  # shanto, kosto, korbo
    return out


def join(cluster, inside: bool, style: dict, sign: str):
    """The letters of joined consonants, and the vowel to use instead of the written one, if any."""
    def one(c):
        return style.get(c) or CONSONANTS[c]

    def double(c):
        return one(c)[0] + one(c)

    pair = "".join(cluster[:2])
    if pair == "কষ":
        return ("kkh" if inside else "kh") + "".join(one(c) for c in cluster[2:]), None
    if pair == "জঞ":
        return "gg" if inside else "g", None
    if pair == "চছ":
        return ("ss" if style.get("ছ") == "s" else "cch") + "".join(one(c) for c in cluster[2:] if c != "ব"), None
    if len(cluster) > 1 and cluster[-1] == "য":  # jo-phola
        rest = cluster[:-1]
        if not inside:
            return "".join(one(c) for c in rest), None  # ব্যা: bag, bank
        if len(rest) == 1 and rest[0] != "র":
            return double(rest[0]), None  # jonno, moddhe
        return "".join(one(c) for c in rest), None
    if len(cluster) > 1 and cluster[-1] == "ব" and not inside:
        return "".join(one(c) for c in cluster[:-1]), None  # দ্বারা: dara
    if len(cluster) > 1 and cluster[-1] == "ব" and cluster[-2] not in "মবরলদগহ":  # bo-phola
        rest = cluster[:-1]
        return (double(rest[0]) if len(rest) == 1 else "".join(one(c) for c in rest)), None
    out = ""
    for k, c in enumerate(cluster):
        nxt = cluster[k + 1] if k + 1 < len(cluster) else ""
        if c == "ঙ" and nxt == "গ":
            out += "n"
        elif c == "ঙ" and nxt:
            out += "n"
        elif c in "ষশ" and nxt in ("ট", "ঠ", "চ", "ন", "ক", "ণ"):
            out += "s"
        elif c == nxt or (c, nxt) in (("ক", "খ"), ("চ", "চ"), ("ত", "থ"), ("দ", "ধ"), ("ট", "ঠ")):
            out += one(c)[0]
        else:
            out += one(c)
    return out, None


def spell(word: str, style: dict, o_end: bool):
    s = sounds(word, style, o_end)
    if not s:
        return None
    out = ""
    for k, (letters, kind) in enumerate(s):
        # কর(ো)তে -> korte: the unwritten o between vowel + consonant and consonant + vowel is not
        # said. Before joined consonants it is: সমস্যা -> somossa.
        if (kind == "S" and not style.get("schwa") and k >= 2 and s[k - 2][1] in "VS"
                and k + 2 < len(s) and s[k + 1][1] == "C" and s[k + 2][1] == "V" and s[k + 1][0] != "y"):
            continue
        out += letters
    return out


def spellings(word: str):
    if word in KNOWN:
        return KNOWN[word].split()
    w = word.replace("ভালবাস", "ভালোবাস").replace("ড" + NUKTA, RRA).replace("ঢ" + NUKTA, RHA).replace("য" + NUKTA, YYA)
    out = []
    for style in STYLES:
        s = spell(w, style, ends_in_o(word))
        if s and len(s) > 1 and s not in out:
            out.append(s)
    return out[:SPELLINGS]


def spoken_words():
    """The words of words_bn.txt, the most used in the subtitles first."""
    with open(os.path.join(ASSETS, "words_bn.txt"), encoding="utf-8") as f:
        ALL.update(normalize(w.strip()) for w in f if w.strip() and not w.startswith("#"))
    counts = collections.Counter()
    with open(os.path.join(DATA, "bn_full.txt"), encoding="utf-8") as f:
        for line in f:
            word, _, n = line.rstrip("\n").rpartition(" ")
            word = normalize(word.strip())
            if n.isdigit() and keep_bn(word) and word in ALL:
                counts[word] += int(n)
    return [w for w, _ in counts.most_common(WORDS)]


def main():
    words = spoken_words()
    taken = set()
    lines = []
    for w in words:
        new = [s for s in spellings(w) if s not in taken]
        if new:
            taken.update(new)
            lines.append(" ".join(new))
    path = os.path.join(ASSETS, "words_banglish.txt")
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# Built {datetime.date.today().isoformat()} by tools/build_banglish.py from words_bn.txt: Bangla words in "
                "English letters, most frequent first, one word with its spellings per line. Sources as in words_bn.txt: "
                "hermitdave/FrequencyWords (OpenSubtitles 2018, CC BY-SA 4.0) and Wikipedia 20231101 (CC BY-SA 3.0).\n")
        f.write("\n".join(lines) + "\n")
    print(f"{len(lines)} words, {len(taken)} spellings, {os.path.getsize(path) / 1e3:.0f} KB")


if __name__ == "__main__":
    main()
