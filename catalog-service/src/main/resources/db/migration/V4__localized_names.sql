alter table categories add column name_hi varchar(255) null;
alter table categories add column name_mr varchar(255) null;
alter table categories add column name_kn varchar(255) null;

alter table products add column name_hi varchar(255) null;
alter table products add column name_mr varchar(255) null;
alter table products add column name_kn varchar(255) null;

-- Seed Hindi / Marathi / Kannada names for existing core categories
update categories set name_hi = 'फल और सब्ज़ियां', name_mr = 'फळे आणि भाज्या', name_kn = 'ಹಣ್ಣುಗಳು & ತರಕಾರಿಗಳು' where category_name = 'Fruits & Vegetables';
update categories set name_hi = 'डेयरी, ब्रेड और अंडे', name_mr = 'दूध, ब्रेड आणि अंडी', name_kn = 'ಡೈರಿ, ಬ್ರೆಡ್ & ಮೊಟ್ಟೆ' where category_name = 'Dairy, Bread & Eggs';
update categories set name_hi = 'ड्रिंक्स और जूस', name_mr = 'पेये आणि ज्यूस', name_kn = 'ಪಾನೀಯಗಳು & ಜ್ಯೂಸ್' where category_name = 'Drinks & Juices';
update categories set name_hi = 'स्नैक्स और नमकीन', name_mr = 'स्नॅक्स आणि चकणा', name_kn = 'ಸ್ನ್ಯಾಕ್ಸ್ & ತಿಂಡಿಗಳು' where category_name = 'Snacks & Munchies';
update categories set name_hi = 'मिठाइयाँ और आइसक्रीम', name_mr = 'मिठाई आणि आईस्क्रीम', name_kn = 'ಸಿಹಿತಿಂಡಿ & ಐಸ್‌ಕ್ರೀಮ್' where category_name = 'Sweets & Ice Creams';
update categories set name_hi = 'आटा, चावल और दाल', name_mr = 'पीठ, तांदूळ आणि डाळ', name_kn = 'ಹಿಟ್ಟು, ಅಕ್ಕಿ & ಬೇಳೆ' where category_name = 'Atta, Rice & Dal';
update categories set name_hi = 'मसाला, तेल और अधिक', name_mr = 'मसाले, तेल आणि इतर', name_kn = 'ಮಸಾಲೆ, ಎಣ್ಣೆ & ಇನ್ನಷ್ಟು' where category_name = 'Masala, Oil & More';
update categories set name_hi = 'घर और पर्सनल केयर', name_mr = 'घर आणि वैयक्तिक निगा', name_kn = 'ಮನೆ & ವೈಯಕ್ತಿಕ ಆರೈಕೆ' where category_name = 'Home & Personal Care';

-- Seed Hindi / Marathi / Kannada names for existing core products
update products set name_hi = 'शिमला सेब', name_mr = 'शिमला सफरचंद', name_kn = 'ಶಿಮ್ಲಾ ಸೇಬು' where product_name = 'Shimla Apple';
update products set name_hi = 'रोबस्टा केला', name_mr = 'रोबस्टा केळी', name_kn = 'ರೋಬಸ್ಟಾ ಬಾಳೆಹಣ್ಣು' where product_name = 'Robusta Banana';
update products set name_hi = 'हाइब्रिड टमाटर', name_mr = 'हायब्रिड टोमॅटो', name_kn = 'ಹೈಬ್ರಿಡ್ ಟೊಮೆಟೊ' where product_name = 'Hybrid Tomato';
update products set name_hi = 'प्याज़', name_mr = 'कांदा', name_kn = 'ಈರುಳ್ಳಿ' where product_name = 'Onion';
update products set name_hi = 'स्ट्रॉबेरी', name_mr = 'स्ट्रॉबेरी', name_kn = 'ಸ್ಟ್ರಾಬೆರಿ' where product_name = 'Strawberry';
update products set name_hi = 'अल्फांसो आम', name_mr = 'हापूस आंबा', name_kn = 'ಆಲ್ಫಾನ್ಸೊ ಮಾವು' where product_name = 'Alphonso Mango';
update products set name_hi = 'फुल क्रीम दूध', name_mr = 'फुल क्रीम दूध', name_kn = 'ಫುಲ್ ಕ್ರೀಮ್ ಹಾಲು' where product_name = 'Full Cream Milk';
update products set name_hi = 'ताज़ा ब्राउन अंडे', name_mr = 'ताजी ब्राऊन अंडी', name_kn = 'ತಾಜಾ ಬ್ರೌನ್ ಮೊಟ್ಟೆಗಳು' where product_name = 'Farm Fresh Brown Eggs';
update products set name_hi = 'नमकीन मक्खन', name_mr = 'खारट लोणी', name_kn = 'ಉಪ್ಪು ಬೆಣ್ಣೆ' where product_name = 'Salted Butter';
update products set name_hi = 'मल्टीग्रेन ब्रेड', name_mr = 'मल्टीग्रेन ब्रेड', name_kn = 'ಮಲ್ಟಿಗ್ರೇನ್ ಬ್ರೆಡ್' where product_name = 'Multigrain Bread';
update products set name_hi = 'बासमती चावल', name_mr = 'बासमती तांदूळ', name_kn = 'ಬಾಸ್ಮತಿ ಅಕ್ಕಿ' where product_name = 'Basmati Rice';
update products set name_hi = 'एक्स्ट्रा वर्जिन जैतून का तेल', name_mr = 'एक्स्ट्रा व्हर्जिन ऑलिव्ह तेल', name_kn = 'ಎಕ್ಸ್ಟ್ರಾ ವರ್ಜಿನ್ ಆಲಿವ್ ಎಣ್ಣೆ' where product_name = 'Extra Virgin Olive Oil';
update products set name_hi = 'गरम मसाला', name_mr = 'गरम मसाला', name_kn = 'ಗರಂ ಮಸಾಲಾ' where product_name = 'Garam Masala';
update products set name_hi = 'ताज़ा संतरे का जूस', name_mr = 'ताजा संत्र्याचा ज्यूस', name_kn = 'ತಾಜಾ ಕಿತ್ತಳೆ ಜ್ಯೂಸ್' where product_name = 'Fresh Orange Juice';
update products set name_hi = 'अरेबिका कॉफ़ी बीन्स', name_mr = 'अरेबिका कॉफी बीन्स', name_kn = 'ಅರೇಬಿಕಾ ಕಾಫಿ ಬೀಜಗಳು' where product_name = 'Arabica Coffee Beans';
update products set name_hi = 'क्लासिक सॉल्टेड पॉपकॉर्न', name_mr = 'क्लासिक सॉल्टेड पॉपकॉर्न', name_kn = 'ಕ್ಲಾಸಿಕ್ ಸಾಲ್ಟೆಡ್ ಪಾಪ್‌ಕಾರ್ನ್' where product_name = 'Classic Salted Popcorn';
update products set name_hi = 'चोको चिप कुकीज़', name_mr = 'चोको चिप कुकीज', name_kn = 'ಚಾಕೊ ಚಿಪ್ ಕುಕೀಸ್' where product_name = 'Choco Chip Cookies';
update products set name_hi = 'बादाम वाली डार्क चॉकलेट', name_mr = 'बदाम डार्क चॉकलेट', name_kn = 'ಬಾದಾಮಿ ಡಾರ್ಕ್ ಚಾಕೊಲೇಟ್' where product_name = 'Dark Chocolate with Almonds';
update products set name_hi = 'वनीला आइसक्रीम कोन', name_mr = 'व्हॅनिला आईस्क्रीम कोन', name_kn = 'ವೆನಿಲ್ಲಾ ಐಸ್‌ಕ್ರೀಮ್ ಕೋನ್' where product_name = 'Vanilla Ice Cream Cone';
update products set name_hi = 'हैंडमेड लैवेंडर साबुन', name_mr = 'हँडमेड लॅव्हेंडर साबण', name_kn = 'ಲ್ಯಾವೆಂಡರ್ ಸಾಬೂನು' where product_name = 'Handmade Lavender Soap';
update products set name_hi = 'फ्रंट लोड लिक्विड डिटर्जेंट', name_mr = 'फ्रंट लोड लिक्विड डिटर्जंट', name_kn = 'ಲಿಕ್ವಿಡ್ ಡಿಟರ್ಜೆಂಟ್' where product_name = 'Front Load Liquid Detergent';
