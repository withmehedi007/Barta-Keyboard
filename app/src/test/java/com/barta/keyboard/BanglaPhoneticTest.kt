package com.barta.keyboard

import com.barta.keyboard.ime.PhoneticWord
import com.barta.keyboard.ime.TextCache
import com.barta.keyboard.keyboard.KeyCode
import com.barta.keyboard.keyboard.KeyboardPage
import com.barta.keyboard.keyboard.LayoutFactory
import com.barta.keyboard.language.BanglaPhonetic
import com.barta.keyboard.language.BanglaPhoneticLanguage
import com.barta.keyboard.language.BanglaProbhatLanguage
import com.barta.keyboard.language.EnglishLanguage
import com.barta.keyboard.language.LanguageRegistry
import com.barta.keyboard.settings.BanglaTyping
import com.barta.keyboard.settings.KeyboardSettings
import com.barta.keyboard.suggest.BanglaText
import com.barta.keyboard.suggest.SoundFix
import com.barta.keyboard.suggest.SoundIndex
import com.barta.keyboard.suggest.WordList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer

/** Bangla typed with English letters: the rules, the word being typed, and "put spelling right". */
class BanglaPhoneticTest {

    private fun nfc(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC)

    private fun pairs(text: String) = text.trim().split(Regex("\\s+")).map { it.substringBefore('=') to it.substringAfter('=') }

    private fun wrong(text: String, answer: (String) -> String) =
        pairs(text).mapNotNull { (typed, want) -> answer(typed).let { if (nfc(it) == nfc(want)) null else "$typed: $it, not $want" } }

    /** The same answers as another phonetic keyboard on the test phone (2026-12-23). */
    @Test
    fun spellsLikeOtherPhoneticKeyboards() = assertEquals(emptyList<String>(), wrong(
        """
            ami=আমি tumi=তুমি amar=আমার tomar=তমার kemon=কেমন acho=আছ achi=আছি ache=আছে bhalo=ভাল valo=ভাল
            korchi=করছি korbo=করব kori=করি korte=করতে bolte=বলতে jete=জেতে khete=খেতে gelam=গেলাম eshechi=এশেছি
            asche=আসছে jabo=জাব jacche=জাচ্ছে hocche=হচ্ছে kotha=কথা bondhu=বন্ধু dhonnobad=ধন্নবাদ
            bhalobashi=ভালবাশি bangladesh=বাংলাদেশ bangla=বাংলা ekhon=এখন ekta=এক্তা ekti=এক্তি dui=দুই tin=তিন
            char=ছার pach=পাছ shat=শাত noy=নয় dosh=দশ onek=অনেক beshi=বেশি khub=খুব shundor=শুন্দর sundor=সুন্দর
            manush=মানুশ desh=দেশ baba=বাবা ma=মা bhai=ভাই bon=বন keno=কেন kokhon=কখন kothay=কথায় kivabe=কিভাবে
            eta=এতা ota=অতা sheta=শেতা tar=তার oi=অই ai=আই ei=এই boi=বই dao=দাও dei=দেই nei=নেই nai=নাই hoy=হয়
            hoyeche=হয়েছে hoyni=হয়নি niye=নিয়ে diye=দিয়ে giye=গিয়ে meye=মেয়ে chele=ছেলে shokal=শকাল bikel=বিকেল
            rat=রাত din=দিন prothom=প্রথম projonmo=প্রজন্ম proshno=প্রশ্ন bishwo=বিশ্ব bisshash=বিসশাশ shikkha=শিক্ষা
            porikkha=পরিক্ষা rokkha=রক্ষা lokkho=লক্ষ ongko=অংক shongko=শংক onko=অনক gan=গান bidyut=বিদ্যুৎ
            biddut=বিদ্দুত bidda=বিদ্দা bidZa=বিদ্যা rritu=ঋতু krrishi=কৃশি hridoy=হৃদয় hrridoy=হৃদয় bhasha=ভাশা
            shesh=শেশ SeS=শেশ krrishNo=কৃশণ uddeshZo=উদ্দেশ্য sadhinota=সাধিনতা swadhinota=স্বাধিনতা shwadhin=শ্বাধিন
            mukti=মুক্তি juddho=জুদ্ধ jonmo=জন্ম akash=আকাশ brishTi=ব্রিশটি bRiSTi=বড়িশটি brrishTi=বৃশটি
            shukro=শুক্র kromo=ক্রম grohon=গ্রহন tren=ত্রেন Tren=ট্রেন Daktar=ডাক্তার DakTar=ডাক্টার bari=বারি
            baRi=বাড়ি gaRi=গাড়ি ghor=ঘর ghoRi=ঘড়ি porha=পরহা ashaRh=আশাঢ় chai=ছাই cai=চাই cha=ছা ca=চা dhaka=ঢাকা
            Dhaka=ঢাকা onuvob=অনুভব bortoman=বরতমান korrmo=কর্ম dhorrmo=ধর্ম borrsha=বর্শা kintu=কিন্তু shanti=শান্তি
            shokti=শক্তি bhokti=ভক্তি rokto=রক্ত ongsho=অংশ bongsho=বংশ mangsho=মাংশ aNgul=আঙুল gonjo=গঞ্জ gonj=গঞ্জ
            inji=ইঞ্জি icche=ইচ্ছে iccha=ইচ্ছা ujjol=উজ্জ্বল ujjwol=উজ্জ্বল kashTho=কাশঠ kaSTho=কাশঠ kaShTho=কাষ্ঠ
            niShThur=নিষ্ঠুর ghonTa=ঘন্টা ghonta=ঘন্তা kanDo=কান্ড bhanDar=ভান্ডার panDa=পান্ডা pondit=পন্দিত
            onno=অন্ন jonno=জন্য jonyo=জন্য jonZo=জন্য sonnZasi=সন্ন্যাসি apni=আপনি tui=তুই tora=তরা amra=আমরা
            ora=অরা she=শে o=অ ar=আর x=এক্স xray=এক্স্রায় exam=এক্সাম box=বক্স qwerty=ক্বেরত্য wari=ওয়ারি
            awaz=আওয়ায haoa=হাওয়া haowa=হাওওয়া khaowa=খাওওয়া khaoa=খাওয়া gaowa=গাওওয়া riksha=রিকশা phul=ফুল
            ful=ফুল fan=ফান van=ভান bhoy=ভয় tOy=তোয় tOI=তৈ tO=তো nou=নউ nOU=নৌ bou=বউ bOU=বৌ moumachi=মউমাছি
            oushodh=অউশধ OUShodh=ঔষধ oikko=অইক্ক OIkko=ঐক্ক OItihasik=ঐতিহাসিক biggan=বিজ্ঞান bigyan=বিগ্যান
            jNGan=জ্ঞান gyan=গ্যান zodi=যদি jodi=যদি zokhon=যখন ZebRa=যেবড়া Yuri=য়ুরি amaY=আমায় ia=ইয়া iu=ইউ
            ea=এয়া eo=এও ua=উয়া ue=উএ ui=উই oa=অয়া oe=অএ koo=কু ae=আএ au=আউ ao=আও ou=অউ kia=কিয়া kio=কিও kiu=কিউ
            kea=কেয়া keo=কেও kua=কুয়া kue=কুএ kui=কুই koa=কয়া koe=কএ kae=কাএ kau=কাউ kao=কাও kii=কিই kuu=কুউ kI=কী
            kU=কূ kO=কো kE=কে kA=কা kk=ক্ক kkh=ক্ষ kt=ক্ত kT=ক্ট kr=ক্র kl=ক্ল kw=ক্ব ks=ক্স kSh=ক্ষ kShN=ক্ষ্ণ
            kShm=ক্ষ্ম kSm=কশ্ম gdh=গ্ধ gn=গ্ন gN=গ্ণ gm=গ্ম gl=গ্ল gr=গ্র gw=গ্ব ghn=ঘ্ন cc=চ্চ cch=চ্ছ cNG=চ্ঞ
            jj=জ্জ jjh=জ্ঝ jw=জ্ব NGc=ঞ্চ NGch=ঞ্ছ NGj=ঞ্জ NGjh=ঞ্ঝ Tt=টত TT=ট্ট Tm=টম TTh=টঠ DD=ড্ড Db=ডব Dm=ডম
            NT=ণ্ট NTh=ণ্ঠ ND=ণ্ড NDh=ণ্ঢ NN=ণ্ণ Nm=ণ্ম Nw=ণ্ব tt=ত্ত tth=ত্থ tn=ত্ন tm=ত্ম tw=ত্ব tr=ত্র thw=থ্ব
            dd=দ্দ ddh=দ্ধ dv=দ্ভ dbh=দ্ভ dm=দ্ম dw=দ্ব dr=দ্র dhn=ধন dhm=ধম dhr=ধ্র nt=ন্ত nT=ন্ট nth=ন্থ nTh=ন্ঠ
            nd=ন্দ nD=ন্ড ndh=ন্ধ nDh=নঢ nn=ন্ন nm=ন্ম nw=ন্ব ns=ন্স nj=ঞ্জ nc=ঞ্চ ngk=ংক ngkh=ংখ ngm=ংম pt=প্ত
            pT=প্ট pn=প্ন pp=প্প pl=প্ল ps=প্স pr=প্র bj=ব্জ bd=ব্দ bdh=ব্ধ bb=ব্ব bl=ব্ল br=ব্র bhr=ভ্র bhl=ভ্ল
            mn=ম্ন mth=মথ mp=ম্প mph=ম্ফ mf=ম্ফ mbh=ম্ভ mv=ম্ভ mr=ম্র lk=ল্ক lT=ল্ট lD=ল্ড lp=ল্প lb=লব lbh=লভ lv=লভ
            lm=ল্ম ll=ল্ল lph=ল্ফ lf=ল্ফ lgu=ল্গু shc=শ্চ shch=শ্ছ shn=শ্ন shm=শ্ম shw=শ্ব shl=শ্ল shr=শ্র ShT=ষ্ট
            ShTh=ষ্ঠ ShN=ষ্ণ Shp=ষ্প Shm=ষ্ম Shk=ষ্ক Shkr=ষ্ক্র sk=স্ক skr=স্ক্র sT=স্ট str=স্ত্র st=স্ত sth=স্থ
            sn=স্ন sp=স্প spr=স্প্র spl=স্প্ল sph=স্ফ sf=স্ফ sw=স্ব sm=স্ম sl=স্ল sr=স্র hn=হ্ন hN=হ্ণ hm=হ্ম hr=হ্র
            hl=হ্ল hw=হ্ব rk=রক rm=রম rt=রত rrk=র্ক rrm=র্ম rrt=র্ত rrZ=র্য rrj=র্জ kY=ক্য kZ=ক্য kh=খ gh=ঘ jh=ঝ Th=ঠ
            Dh=ঢ th=থ dh=ধ ph=ফ bh=ভ sh=শ Sh=ষ ng=ং Ng=ঙ NG=ঞ R=ড় Rh=ঢ় S=শ N=ণ hT=হট ntr=ন্ত্র ndr=ন্দ্র nTr=ন্ট্র
            nDr=ন্ড্র mpr=ম্প্র mbr=ম্ব্র ndhr=ন্ধ্র STr=শট্র shT=শট sTh=সঠ sTr=স্ট্র hrri=হৃ rri=ঋ krri=কৃ Srri=শৃ
            ttw=ত্ত্ব tty=ত্ত্য kty=ক্ত্য kkhm=ক্ষ্ম kkhN=ক্ষ্ণ rrkkh=র্ক্ষ rrdh=র্ধ rrjj=র্জ্জ ShTr=ষ্ট্র ShTy=ষ্ট্য
            ndy=ন্দ্য nty=ন্ত্য nyo=ন্য mbo=ম্ব nmo=ন্ম kjk=কজক bhumi=ভুমি vumi=ভুমি sThan=সঠান
        """,
    ) { BanglaPhonetic.convert(it) })

    /** Where Barta gives the usual Bangla spelling and that keyboard does not. */
    @Test
    fun ownRules() = assertEquals(emptyList<String>(), wrong(
        """
            hochche=হচ্ছে ichchhe=ইচ্ছে kichhu=কিছু songe=সঙ্গে onggo=অঙ্গ rong=রং raat=রাত gaan=গান
            tomra=তোমরা apnar=আপনার apnio=আপনিও jodio=যদিও jonnoi=জন্যই dhakar=ঢাকার dhakate=ঢাকাতে
            phone=ফোন phoner=ফোনের phonei=ফোনই school=স্কুল schoole=স্কুলে schooler=স্কুলের schoolo=স্কুলও
        """,
    ) { BanglaPhonetic.convert(it) })

    @Test
    fun vowelTakesItsFormFromTheTextBefore() {
        assertEquals("ে", BanglaPhonetic.convert("e", 'র'))
        assertEquals("এ", BanglaPhonetic.convert("e", ' '))
        assertEquals("ই", BanglaPhonetic.convert("i", 'া'))
        // No joining with a word that is finished.
        assertEquals("ত", BanglaPhonetic.convert("t", 'ক'))
    }

    @Test
    fun marksGoIntoTheWord() = assertEquals(nfc("চাঁদ"), nfc(BanglaPhonetic.convert("caঁd")))

    @Test
    fun deleteTakesBackWhatIsSeen() {
        val word = PhoneticWord()
        "bhalo".forEach { word.add(it, null) }
        assertEquals("ভাল", word.shown)
        assertEquals("ভা", word.removeLast())
        assertEquals("ভ", word.removeLast())
        word.removeLast()
        assertEquals("", word.removeLast())
        assertFalse(word.isActive)
    }

    private val list by lazy { WordList.read(File("src/main/assets/words_bn.txt").inputStream()) }
    private val sounds by lazy { SoundIndex(list) }

    private fun finished(typed: String): String {
        val word = BanglaPhonetic.convert(typed)
        return SoundFix.find(typed, BanglaText.key(word), list, sounds) { false } ?: word
    }

    /** Common spellings from chats give the word meant, once the word ends. */
    @Test
    fun chatSpellings() = assertEquals(emptyList<String>(), wrong(
        """
            ami=আমি tumi=তুমি tomar=তোমার tomake=তোমাকে amake=আমাকে amader=আমাদের tomader=তোমাদের se=সে she=সে
            tara=তারা ora=ওরা o=ও era=এরা eta=এটা ota=ওটা sheta=সেটা seta=সেটা ki=কি keno=কেন kothay=কোথায়
            kokhon=কখন kivabe=কিভাবে kemon=কেমন kobe=কবে koto=কত acho=আছো achen=আছেন achi=আছি ache=আছে nei=নেই
            nai=নাই na=না ha=হা ho=হ hobe=হবে hoyeche=হয়েছে hoyechilo=হয়েছিল hocche=হচ্ছে hochche=হচ্ছে korchi=করছি
            korteche=করতেছে korben=করবেন koren=করেন koro=করো korte=করতে korlam=করলাম kore=করে korle=করলে
            jacchi=যাচ্ছি jachchi=যাচ্ছি jai=যাই jao=যাও jete=যেতে gelam=গেলাম geche=গেছে giye=গিয়ে aschi=আসছি
            asche=আসছে esho=এসো eso=এসো ashen=আসেন kheyecho=খেয়েছ khete=খেতে khawa=খাওয়া khaoa=খাওয়া valo=ভালো
            bhalo=ভালো bhalobashi=ভালোবাসি valobasha=ভালোবাসা kharap=খারাপ onek=অনেক ektu=একটু ekta=একটা ekti=একটি
            duita=দুইটা sob=সব shob=সব shobai=সবাই kichu=কিছু kichhu=কিছু kono=কোনো kotha=কথা bolo=বলো bolte=বলতে
            bolchi=বলছি bolen=বলেন bari=বাড়ি basa=বাসা basha=বাসা baba=বাবা ma=মা vai=ভাই bhai=ভাই bondhu=বন্ধু
            manush=মানুষ manus=মানুষ meye=মেয়ে chele=ছেলে shomoy=সময় somoy=সময় aj=আজ ajke=আজকে kal=কাল kalke=কালকে
            ekhon=এখন tokhon=তখন din=দিন rat=রাত shokal=সকাল sokal=সকাল bikal=বিকাল dupur=দুপুর kaj=কাজ taka=টাকা
            phone=ফোন fon=ফোন boi=বই school=স্কুল porashona=পড়াশোনা porikkha=পরীক্ষা shikkhok=শিক্ষক
            bissobiddaloy=বিশ্ববিদ্যালয় daktar=ডাক্তার oshudh=ওষুধ shorir=শরীর oshustho=অসুস্থ shustho=সুস্থ
            dhonnobad=ধন্যবাদ dhormo=ধর্ম kormo=কর্ম sundor=সুন্দর shundor=সুন্দর bangladesh=বাংলাদেশ bangla=বাংলা
            desh=দেশ deshe=দেশে prithibi=পৃথিবী akash=আকাশ brishti=বৃষ্টি bristi=বৃষ্টি nodi=নদী pani=পানি gach=গাছ
            ful=ফুল phul=ফুল pakhi=পাখি shathe=সাথে sathe=সাথে jonno=জন্য theke=থেকে diye=দিয়ে niye=নিয়ে
            kintu=কিন্তু tahole=তাহলে tai=তাই abar=আবার age=আগে pore=পরে por=পর ekbar=একবার protidin=প্রতিদিন
            shudhu=শুধু sudhu=শুধু thik=ঠিক bujhte=বুঝতে bujhi=বুঝি bujhlam=বুঝলাম dekha=দেখা dekhte=দেখতে dekhi=দেখি
            shunte=শুনতে jani=জানি janina=জানিনা janen=জানেন mone=মনে hoy=হয় chai=চাই cai=চাই chao=চাও dorkar=দরকার
            lagbe=লাগবে parina=পারিনা pari=পারি paren=পারেন thako=থাকো thakbe=থাকবে cholo=চলো chole=চলে eid=ঈদ
            allah=আল্লাহ namaj=নামাজ roja=রোজা salam=সালাম dua=দুয়া ghum=ঘুম raat=রাত ghor=ঘর gari=গাড়ি
            rasta=রাস্তা bajar=বাজার khabar=খাবার bhat=ভাত vat=ভাত mach=মাছ mangsho=মাংস mangso=মাংস cha=চা
            chini=চিনি dudh=দুধ dim=ডিম notun=নতুন puran=পুরান purono=পুরনো boro=বড় choto=ছোট chotto=ছোট্ট lal=লাল
            shada=সাদা sada=সাদা kalo=কালো shobuj=সবুজ prothom=প্রথম shesh=শেষ ses=শেষ majhe=মাঝে vitore=ভিতরে
            bhitore=ভিতরে baire=বাইরে upor=উপর upore=উপরে niche=নিচে samne=সামনে pichone=পিছনে pashe=পাশে
            shomossha=সমস্যা somossa=সমস্যা proshno=প্রশ্ন uttor=উত্তর shotti=সত্যি sotti=সত্যি mittha=মিথ্যা
            itihas=ইতিহাস biggan=বিজ্ঞান shadhinota=স্বাধীনতা muktijuddho=মুক্তিযুদ্ধ shorkar=সরকার sorkar=সরকার
            rajniti=রাজনীতি songbad=সংবাদ khobor=খবর songe=সঙ্গে shonge=সঙ্গে rong=রং ongsho=অংশ bangali=বাঙালি
        """,
    ) { finished(it) })

    @Test
    fun realWordsStay() {
        for (typed in listOf("ha", "karrbon", "porrbo", "poRa", "paRa", "Dim", "shikha", "bikal", "nil")) {
            assertEquals(typed, nfc(BanglaPhonetic.convert(typed)), nfc(finished(typed)))
        }
    }

    @Test
    fun removedWordIsNotPutIn() {
        val key = BanglaText.key("জাব")
        assertNull(SoundFix.find("jab", key, list, sounds) { true })
    }

    @Test
    fun languagesFollowTheSetting() {
        val s = KeyboardSettings()
        assertEquals(listOf(EnglishLanguage, BanglaProbhatLanguage), LanguageRegistry.chosen(s))
        val phonetic = s.copy(banglaTyping = BanglaTyping.PHONETIC, languageId = BanglaProbhatLanguage.id)
        assertEquals(listOf(EnglishLanguage, BanglaPhoneticLanguage), LanguageRegistry.chosen(phonetic))
        // Probhat was in use when it was switched off: Bangla stays, typed the other way.
        assertEquals(BanglaPhoneticLanguage, LanguageRegistry.current(phonetic))
        assertEquals(EnglishLanguage, LanguageRegistry.current(phonetic.copy(languageId = "en")))
        assertEquals(3, LanguageRegistry.chosen(s.copy(banglaTyping = BanglaTyping.BOTH)).size)
    }

    /** The English letter keys, with Bangla digits. */
    @Test
    fun keysAreEnglishLetters() {
        val s = KeyboardSettings(numberRow = false)
        fun letters(lang: com.barta.keyboard.language.InputLanguage) =
            LayoutFactory.build(lang, KeyboardPage.ALPHA, s, false, false).rows.flatMap { it.keys }
                .filter { it.code == KeyCode.CHAR && it.label.singleOrNull()?.let(BanglaPhonetic::isLetter) == true }.map { it.label }
        assertEquals(26, letters(BanglaPhoneticLanguage).size)
        assertEquals(letters(EnglishLanguage), letters(BanglaPhoneticLanguage))
    }

    @Test
    fun cacheFollowsTheWord() {
        val cache = TextCache()
        cache.reset(0, 0)
        assertFalse(cache.onSelection(5, 5)) // a cursor the keyboard did not move
        cache.replaced(0, "স")
        cache.replaced(1, "শ")
        cache.replaced(1, "শা")
        assertTrue(cache.onSelection(6, 6)) // a late report
        assertTrue(cache.onSelection(7, 7))
        assertFalse(cache.onSelection(2, 2))
    }
}
