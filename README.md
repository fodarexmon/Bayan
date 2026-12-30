<div dir="rtl">

# بيان — قاموس StarDict ملون بدون إنترنت

تطبيق أندرويد (Kotlin + Compose) لأربعة اتجاهات: عربي-عربي، عربي-إنجليزي، إنجليزي-إنجليزي، إنجليزي-عربي.

## رفع المشروع على GitHub
1. أنشئ مشروعًا **عامًا (Public)**، لأن التطبيق ينزّل القواميس من روابط عامة.
2. ارفع محتويات هذا المجلد كما هي، بحيث يكون مجلد `dictionaries` في أول المشروع، على فرع `main`.
3. افتح تبويب Actions: سيُبنى ملف APK تلقائيًا، واسم مشروعك مسجل بداخله.

إذا استخدمت الـ APK الجاهز بدلًا من ذلك: القواميس ← للتنزيل ← اكتب `اسم المستخدم/اسم المشروع` مرة واحدة.

## إضافة قاموس إلى المشروع
ضع ملف zip فيه ملفات StarDict داخل `dictionaries`، وأضف له سطرًا في `dictionaries/catalog.json` بحجمه و`sha256` الخاص به. المشروع عام، فلا ترفع إلا ما تسمح رخصته بالتوزيع. القواميس التجارية التي تملكها استوردها من داخل التطبيق.

</div>

## Dictionary sources

| Files | Source | Licence |
|---|---|---|
| lisan-al-arab, sihah, maqayis, mufradat | Classical works, text from [wizsk/mujamalat](https://github.com/wizsk/mujamalat); modern editors' footnotes removed | Public domain works |
| mukhtar-al-sihah, al-qamus-al-muhit, taj-al-arus | [خزانة المعاجم by samt-qa](https://github.com/samt-qa/khizanat-almaajim/tree/f0faa08f5d21c512f9b66bd7929c8fd19f408562) | Classical texts, structured data [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), Bayan root links as below |
| lane-lexicon | E. W. Lane (1863), text from wizsk/mujamalat | Public domain work |
| buckwalter-ar-en | AraMorph 1.0 lexicon, © 2002 QAMUS LLC, © 2002 Trustees of the University of Pennsylvania | GPL-2.0 |
| modern-en-ar | Inverted from the Buckwalter lexicon and Wiktionary | GPL-2.0 / CC BY-SA 3.0 |
| arabic-wordnet-*, arabic-synonyms | Arabic WordNet v2 via [omwn/omw-data](https://github.com/omwn/omw-data), glosses from WordNet 3.0 | CC BY-SA 3.0 / WordNet License |
| wiktionary-* | [Vuizur/Wiktionary-Dictionaries](https://github.com/Vuizur/Wiktionary-Dictionaries) | CC BY-SA 3.0 / GFDL |
| freedict-archive-en-ar, freedict2-archive-en-ar, freedict2-archive-ar-en | Arabeyes via [FreeDict](https://stardict.uber.space/freedict.de/) and [FreeDict2](https://stardict.uber.space/freedict2/) | GPL (0.0.2), GPL-2.0-or-later (0.6.2). See SOURCE.txt and COPYING.txt inside each ZIP. |
| freedict-ar-en, freedict-en-ar | [FreeDict](https://github.com/freedict/fd-dictionaries), data by Arabeyes.org | GPL-2.0-or-later |
| open-english-wordnet | [Open English WordNet](https://github.com/globalwordnet/english-wordnet), © The Open English WordNet Team, derived from Princeton WordNet | CC BY 4.0 / WordNet License |
| gcide | [GNU Collaborative International Dictionary of English](https://gcide.gnu.org.ua), from Webster 1913 | GPL-3.0-or-later |
| moby-thesaurus | Moby Thesaurus II by Grady Ward | Public domain |
| roget-1911 | Roget's Thesaurus (1911), prepared by MICRA, Inc. | Public domain |
| cmu-pronunciation | [CMUdict](https://github.com/cmusphinx/cmudict), © 1993-2015 Carnegie Mellon University; converted to IPA | BSD-2-Clause |
| wordnet | Princeton University, WordNet 3.0 | WordNet License |

Word-to-root links in the classical dictionaries come from Buckwalter and [Arramooz](https://github.com/linuxscout/arramooz) (GPL).
The root finder's data (`app/src/main/assets/roots.txt`) is built by `tools/build_roots.py` from the AraMorph 1.0 tables (GPL-2.0), Arramooz (GPL) and the root lists of the classical dictionaries.
All files were converted by `tools/build_dictionaries.py`, which is their source form. Fonts: Tajawal and Amiri (SIL OFL 1.1).

## Rebuild the three Khizana dictionaries

Run `python3 tools/build_dictionaries.py /path/to/khizanat-almaajim dictionaries khizana` with the linked revision and the existing `dictionaries/lisan-al-arab.zip`. The converter omits edition vocalisation and page metadata, skips empty entries (10 in Taj), formats the Arabic text for Bayan and reuses word-to-root links from the shipped Lisan. The source data licence is in [LICENSE-DATA.md](https://github.com/samt-qa/khizanat-almaajim/blob/f0faa08f5d21c512f9b66bd7929c8fd19f408562/LICENSE-DATA.md).

## Rebuild the archived Arabeyes dictionaries

Download the three original StarDict tarballs from the archive entries’ `source` URLs in `dictionaries/catalog.json` into one directory. Run `python3 tools/build_dictionaries.py /path/to/tarballs dictionaries freedict-archive`. This verifies the source hashes, repairs padded index records in FreeDict2, and preserves the original notices. The archived editions overlap with the current FreeDict releases and can be installed independently.

## Tests

    adb push dictionaries /data/local/tmp/
    ./gradlew connectedDebugAndroidTest
