package com.gmart.service;

import com.gmart.entity.Product;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpellingMatcherTest {

    private static final String VEG = "Fruits & Vegetables";
    private static final String DAIRY = "Dairy, Bread & Eggs";

    private static final List<Product> SHOP = List.of(
            product("Shimla Apple", VEG, "शिमला सेब"), product("Robusta Banana", VEG, "रोबस्टा केला"),
            product("Hybrid Tomato", VEG, "हाइब्रिड टमाटर"), product("Onion", VEG, "प्याज़"),
            product("Strawberry", VEG, "स्ट्रॉबेरी"), product("Alphonso Mango", VEG, "अल्फांसो आम"),
            product("Full Cream Milk", DAIRY, "फुल क्रीम दूध"), product("Farm Fresh Brown Eggs", DAIRY, "ताज़ा ब्राउन अंडे"),
            product("Salted Butter", DAIRY, "नमकीन मक्खन"), product("Multigrain Bread", DAIRY, "मल्टीग्रेन ब्रेड"),
            product("Basmati Rice", "Atta, Rice & Dal", "बासमती चावल"),
            product("Extra Virgin Olive Oil", "Masala, Oil & More", null), product("Garam Masala", "Masala, Oil & More", null),
            product("Fresh Orange Juice", "Drinks & Juices", null), product("Arabica Coffee Beans", "Drinks & Juices", null),
            product("Classic Salted Popcorn", "Snacks & Munchies", null), product("Choco Chip Cookies", "Snacks & Munchies", null),
            product("Dark Chocolate with Almonds", "Sweets & Ice Creams", null),
            product("Vanilla Ice Cream Cone", "Sweets & Ice Creams", null),
            product("Handmade Lavender Soap", "Home & Personal Care", null),
            product("Front Load Liquid Detergent", "Home & Personal Care", null), product("Brinjal", VEG, null));

    private static Product product(String name, String category, String nameHi) {
        Product p = new Product(null, name, "Fresh and tasty, delivered crunchy", category, BigDecimal.TEN, null);
        p.setNameHi(nameHi);
        return p;
    }

    private static List<String> find(String query) {
        return SpellingMatcher.closest(SHOP, query).stream().map(Product::getProductName).toList();
    }

    @ParameterizedTest
    @CsvSource({
            "tomatoe, Hybrid Tomato", "tomatoes, Hybrid Tomato", "tomatos, Hybrid Tomato", "tamato, Hybrid Tomato",
            "TOMATTO, Hybrid Tomato", "tomaot, Hybrid Tomato", "bananna, Robusta Banana", "banans, Robusta Banana",
            "aple, Shimla Apple", "appel, Shimla Apple", "strawbery, Strawberry", "strawberries, Strawberry",
            "strewbe, Strawberry", "onoin, Onion", "mangoes, Alphonso Mango", "brinjel, Brinjal",
            "milc, Full Cream Milk", "mikl, Full Cream Milk", "bred, Multigrain Bread", "buter, Salted Butter",
            "choclate, Dark Chocolate with Almonds", "vanila, Vanilla Ice Cream Cone", "icecream, Vanilla Ice Cream Cone",
            "cream ice, Vanilla Ice Cream Cone", "ice creem, Vanilla Ice Cream Cone", "pop corn, Classic Salted Popcorn",
            "cofee, Arabica Coffee Beans", "coffe beens, Arabica Coffee Beans", "detergant, Front Load Liquid Detergent",
            "basmti rise, Basmati Rice", "lavander sope, Handmade Lavender Soap", "orenge juce, Fresh Orange Juice",
            "fresh tomatoe 1 kg, Hybrid Tomato", "tomatoe 500g, Hybrid Tomato", "amul buttr, Salted Butter",
            "टमटर, Hybrid Tomato", "टमाटार, Hybrid Tomato", "प्याज, Onion", "मख्खन, Salted Butter"})
    void findsTheProductThatWasMeant(String typed, String product) {
        assertThat(find(typed)).containsExactly(product);
    }

    @ParameterizedTest
    @ValueSource(strings = {"price", "coke", "cake", "fish", "meat", "beer", "paneer", "shampoo", "xyz", "zzzzzzzz", "ab",
            "chicken", "water", "sugar", "dog food", "a", "1 kg", "fresh", "%", "!!!", "   ", "'; drop table"})
    void doesNotInventAMatch(String typed) {
        assertThat(find(typed)).isEmpty();
    }

    private static List<String> local(String query) {
        return SpellingMatcher.translated(SHOP, query).stream().map(Product::getProductName).toList();
    }

    @ParameterizedTest
    @CsvSource({
            "pyaz, Onion", "pyaaz, Onion", "piyaz, Onion", "pyaj, Onion", "Pyaaz 1 kg, Onion", "kanda, Onion", "eerulli, Onion",
            "tamatar, Hybrid Tomato", "tamaatar, Hybrid Tomato", "seb, Shimla Apple", "kela, Robusta Banana",
            "balehannu, Robusta Banana", "bale hannu, Robusta Banana", "aam, Alphonso Mango", "amba, Alphonso Mango",
            "doodh, Full Cream Milk", "dudh, Full Cream Milk", "haalu, Full Cream Milk", "halu, Full Cream Milk",
            "doodh 1 litre, Full Cream Milk", "anda, Farm Fresh Brown Eggs", "ande, Farm Fresh Brown Eggs",
            "makkhan, Salted Butter", "benne, Salted Butter", "chawal, Basmati Rice", "chaval, Basmati Rice",
            "basmati chawal, Basmati Rice", "tandul, Basmati Rice", "akki, Basmati Rice", "tel, Extra Virgin Olive Oil",
            "baingan, Brinjal", "vangi, Brinjal", "sabun, Handmade Lavender Soap", "saboon, Handmade Lavender Soap",
            "badam, Dark Chocolate with Almonds", "kaapi, Arabica Coffee Beans", "biskut, Choco Chip Cookies"})
    void understandsLocalWordsInEnglishLetters(String typed, String product) {
        assertThat(local(typed)).containsExactly(product);
    }

    @Test
    void localWordsForCategoriesAndPairs() {
        assertThat(local("sabzi")).hasSize(7).contains("Onion", "Brinjal");
        assertThat(local("namak")).isEmpty(); // no salt here; salted butter isn't salt
        assertThat(GroceryWords.meanings("kalimirch")).containsExactly("pepper");
        List<Product> spices = List.of(product("Black Pepper", "Masala", null), product("Red Chilli Powder", "Masala", null),
                product("Green Capsicum", VEG, null), product("Lady Finger", VEG, null));
        assertThat(SpellingMatcher.translated(spices, "kali mirch")).containsExactly(spices.get(0));
        assertThat(SpellingMatcher.translated(spices, "mirchi")).containsExactly(spices.get(1));
        assertThat(SpellingMatcher.translated(spices, "shimla mirch")).containsExactly(spices.get(2));
        assertThat(SpellingMatcher.translated(spices, "bhindi")).containsExactly(spices.get(3));
        assertThat(find("amul doodh")).containsExactly("Full Cream Milk"); // a brand we don't have
    }

    /** An English word must never be taken for a local one. */
    @ParameterizedTest
    @ValueSource(strings = {"onion", "potato", "tomato", "apple", "banana", "mango", "milk", "butter", "cheese", "egg", "eggs",
            "rice", "bread", "oil", "salt", "sugar", "tea", "coffee", "juice", "soap", "bean", "beans", "peas", "corn", "cake",
            "chips", "chocolate", "cream", "ice", "honey", "jam", "sauce", "ketchup", "noodles", "pasta", "soup", "oats", "nuts",
            "meat", "fish", "chicken", "lemon", "lime", "mint", "berry", "cherry", "plum", "pear", "peach", "kiwi", "melon",
            "grape", "fig", "date", "dates", "beet", "leek", "kale", "ginger", "garlic", "good", "cool", "wool", "tool", "tissue",
            "paper", "towel", "brush", "paste", "shampoo", "lotion", "powder", "candle", "candy", "gum", "toffee", "pizza",
            "burger", "roll", "wheat", "flour", "barley", "rye", "rolls", "wine", "beer", "cola", "coke", "soda", "water",
            "diaper", "wipes", "battery", "bulb", "food", "dog", "cat", "pan", "pot", "cup", "lid", "bag", "bell",
            "ball", "doll", "pen", "pencil", "keel", "male", "tall", "mild", "hot", "red", "green", "black", "white", "brown"})
    void englishWordsAreLeftAlone(String word) {
        assertThat(GroceryWords.meanings(word)).isEmpty();
    }

    @Test
    void misspeltCategoryShowsTheCategory() {
        assertThat(find("vegitables")).contains("Onion", "Brinjal").doesNotContain("Salted Butter").hasSize(7);
    }

    @Test
    void onlyTheBestGroupIsShown() {
        assertThat(find("salted buttr")).containsExactly("Salted Butter"); // not the popcorn
        assertThat(find("saltd")).containsExactly("Salted Butter", "Classic Salted Popcorn");
    }

    @Test
    void longTextAndBigCatalogStayQuick() {
        List<Product> many = new ArrayList<>();
        for (int i = 0; i < 20_000; i++) many.add(product("Item" + i + " Sample Thing", VEG, null));
        long start = System.nanoTime();
        SpellingMatcher.closest(many, "smaple thnig qwertyuiop asdfghjkl zxcvbnm poiuytre ".repeat(200));
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5_000);
        assertThat(SpellingMatcher.closest(SHOP, null)).isEmpty();
    }
}
