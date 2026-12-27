package com.gmart.service;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Hindi, Marathi and Kannada grocery words typed in English letters: "pyaz", "kanda" and "eerulli"
 * all mean onion. There is no fixed spelling, so words are compared by how they sound
 * ({@link #sound}): pyaz, pyaaz, piyaz and pyaj are one word.
 *
 * <p>To add a word, put it on the line of its English meaning. Leave out words that are also common
 * English grocery words, and names shops use as they are (paneer, basmati, atta): those are found anyway.
 */
final class GroceryWords {

    /** English meanings (any of them) = words. Two words written together, like "kalimirch", are also found apart. */
    private static final String WORDS = """
            onion = pyaz, pyaaz, piyaz, kanda, kaanda, eerulli, irulli, ullagaddi
            potato = aloo, aalu, batata, alugadde, aloogedde
            tomato = tamatar, tamater, timatar
            brinjal, eggplant, aubergine = baingan, baigan, vangi, badanekai, badanekayi
            okra, lady finger, ladyfinger, bhindi = bhindi, bhendi, bendekai, bendekayi
            carrot = gajar, gajjari
            cabbage = pattagobhi, patta gobi, bandgobi, kobi, elekosu
            cauliflower = gobi, gobhi, phoolgobi, phulgobi, hookosu
            spinach, palak = palak, paalak
            pea = matar, muttar, vatana, batani
            chilli, chili, chilly = mirch, mirchi, hari mirch, menasinakai, menasinakayi
            capsicum = shimla mirch, dhobli mirchi, dhabbu mirchi, donne menasinakai
            ginger = adrak, adarak, shunti
            garlic = lahsun, lehsun, lasun, lasoon, bellulli
            coriander = dhania, dhaniya, kothimbir, kottambari
            mint, pudina = pudina
            cucumber = kheera, khira, kakdi, kakadi, southekai, southekayi
            radish = mooli, mullangi
            beetroot, beet = chukandar
            bottle gourd = lauki, dudhi bhopla, sorekai
            bitter gourd = karela, karle, hagalakai
            pumpkin = kaddu, bhopla, kumbalakai
            drumstick = sahjan, shevga, nuggekai
            mushroom = khumbi, anabe
            sweet potato = shakarkand, ratale
            vegetable = sabzi, sabji, subzi, bhaji, bhajya, tarkari, tarakari

            apple = seb, saeb, safarchand, sebu
            banana = kela, kele, keli, balehannu, bale hannu
            mango = aam, amba, aamba, hapus, mavu, mavina hannu
            orange = santra, santara, santri, kittale
            grape = angoor, draksha, drakshi, drakshe
            lemon = nimbu, neembu, nimboo, limbu, nimbe
            watermelon = tarbuj, tarbooz, kalingad, kallangadi
            papaya = papita, pappaya hannu
            pomegranate = anar, anaar, dalimb, dalimbe
            guava = amrud, amrood, peru, seebe
            pineapple = ananas, anaanas
            strawberry = istroberi
            coconut = nariyal, nariyel, naral, tenginakai, tenginakayi
            fruit = phal, fal, phale, hannu, hannugalu

            milk = doodh, dudh, doodha, haalu
            curd, yogurt, yoghurt, dahi = dahi, mosaru
            butter = makhan, makkhan, loni, benne
            ghee = tup, toop, tuppa
            buttermilk, chaas = chaas, chhaas, chach, taak, majjige
            cheese, paneer = panir
            egg = anda, ande, andaa, andi, motte
            cream, malai = malai

            rice = chawal, chaval, tandul, akki
            wheat = gehu, gehun, gahu, godhi
            flour, atta = aata, hittu
            gram flour, besan = besan
            semolina, suji, sooji, rava = suji, sooji, rawa
            poha, flattened rice = pohe, avalakki
            lentil, dal, daal = daal, varan, bele
            toor, tur, arhar = arhar, toor, togari
            moong, mung = moong, mugachi, hesaru
            urad = udid, uddina
            chana, chickpea = chana, chole, chhole, harbhara, kadale
            kidney bean, rajma = rajma

            sugar = chini, cheeni, shakkar, sakhar, sakkare
            salt = namak, mith, meeth, uppu
            jaggery, gur, gud = gur, gul, bella
            honey = shahad, shehad, madh, jenu, jenutuppa
            oil = tel, thel, enne
            spice, masala = masale, masaale
            turmeric, haldi = haldi, halad, arishina
            cumin, jeera = jeera, jira, zeera, jeerige
            mustard = sarson, sarso, mohri, sasive
            pepper = kali mirch, kala mirch, mire, kari menasu
            cardamom, elaichi = elaichi, ilaichi, velchi, elakki
            clove = laung, lavang, lavanga
            cinnamon = dalchini, chakke
            fenugreek, methi = methi, menthe, menthya
            sesame, til = til, ellu
            tamarind, imli = imli, chinch, hunase, hunasehannu
            asafoetida, hing = hing, ingu
            groundnut, peanut = moongfali, mungfali, moongphali, shengdana, shengadane, kadalekai
            cashew = kaju, godambi
            almond = badam, badaam, baadaami
            raisin = kishmish, manuka, bedane, drakshi
            pickle = achar, achaar, lonche, loncha, uppinakai
            papad = pappad, happala

            tea = chai, chay, chaha, chaya
            coffee = kofi, kapi, kaapi
            water = pani, paani, neeru
            juice = ras, sharbat, sherbet
            bread = pav, paav, roti, double roti
            cookie, biscuit = biskut, biskit, biscoot
            sweet = mithai, sihi
            fish = machli, machhli, machhi, masoli, meenu
            prawn, shrimp = jhinga, kolambi, sigadi
            chicken = murgi, murga, kombdi, koli mamsa
            meat, mutton = gosht, mamsa

            soap = sabun, saboon, saban, sabbakara
            detergent = kapde dhone, sarf
            broom = jhadu, jhaadu, zadu, porake
            """;

    private static final Map<String, Set<String>> BY_SOUND = new HashMap<>();

    static {
        for (String line : WORDS.split("\n")) {
            if (line.isBlank()) continue;
            String[] sides = line.split("=");
            List<String> meanings = List.of(sides[0].trim().split("\\s*,\\s*"));
            for (String word : sides[1].trim().split("\\s*,\\s*")) {
                BY_SOUND.computeIfAbsent(sound(word.replace(" ", "")), k -> new LinkedHashSet<>())
                        .addAll(meanings.stream().map(m -> m.replace(" ", "")).toList());
            }
        }
    }

    private GroceryWords() {
    }

    /** English words for it, two-word ones written together ("bottlegourd"); empty when not known. */
    static Set<String> meanings(String word) {
        return word.length() < 3 ? Set.of() : BY_SOUND.getOrDefault(sound(word), Set.of());
    }

    /** The same text for spellings that sound the same. Only for comparing. */
    static String sound(String word) {
        return word
                .replace("ee", "i").replace("oo", "u").replace("ph", "f")
                .replace("iya", "ya").replace("ia", "ya")
                .replace('w', 'v').replace('z', 'j')
                .replaceAll("(.)\\1+", "$1")
                .replaceAll("(?<=[bdgkt])h|(?<=ch)h", "");
    }
}
