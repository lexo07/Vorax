package io.github.lexlavelock.vorax;

// Measured by jaw.py from the shipped recordings. One hex digit per game tick.
final class VoiceLevels {
    static String forClip(String path){
        return switch(path){
            case "breath0" -> "1368acddefffffffeefecb8520";
            case "breath1" -> "01347adeffeeeddcddddbbbccccba8520";
            case "cast0" -> "69cdefedba8885200000";
            case "chase_1" -> "8bdddeeefeffeeeeedeeeeddeeeedddeeeeeeeeedddddeedeeedeeeeeeeeefffffffffffeeffeedb8888655544332222111000000000000000000000000000000000000000000";
            case "chase_2" -> "8ceeeeeeeeeeeeeeeeefffffffffffffffffffffeefffeefeefffffffffffffffffffffffffffedb9766655433322111100000000000000000000000000000000000000000000";
            case "chase_3" -> "8dfffefffffffffeeeeeeeeefeeeeeefffeeeeefffeeeefffeeefffffffeffffffffffeefeeeeddb9765544433222111100000000000000000000000000000000000000000000";
            case "chase_4" -> "9ceeeeefeeeeeeffeeeeeeefffffffffeeefeeefffffeeefffffffeefeefffffeeeeeefffeeeddcb8654444333211110000000000000000000000000000000000000000000000";
            case "cry0" -> "8bdedddeeeedeeeeeeeeeeeeeeeeeffffffeeffeedcaaa9877765444333222111000000";
            case "cry1" -> "8ceeefffffeeefffeefffeffeffffffeeeeeffffeeeedda865544433321111100000000000000";
            case "death0" -> "9deddeeeddedddddddddeeeeeeeeeeeffffffeeeeeeeeeddcdddccccccbbaa99988776766555554444443333332222111000000000000";
            case "echo0" -> "000235aceeeeeeeefffeeefeeeeeffffffffffffeeeeedca8643211110000";
            case "grip0" -> "0000000012335adeefffeefffffeeffffffeddcccb9620";
            case "grip1" -> "00012369bcdeeedeeffffffffeeeeeeeedccccbbb97530";
            case "grip2" -> "000000000000112369ceffffffffffeedddddeeeeddcccb950";
            case "grip3" -> "000011358bdeeeeefffffefffeeeeeddcccdccbbbbaaa9876420";
            case "grip4" -> "4adffffffffeffeeeeddddddc9620";
            case "growling0" -> "01469bcdeeeeedeedddcccba9987878798aaabaccccbcdefffffffeeedeedeeddeddddcdcccbcba978788754654210000000000000000000";
            case "hurt0" -> "9dffffd90";
            case "lurking0" -> "0000001369abbbccccccccdeeeeeffedbcdeeeeeddddddcccbbddeeeffffeeeeedcbabbccccddeeeefeeeeedeeeeeddeeddeeeeedddccccb99a9887665554554444433210000";
            case "lurking1" -> "37acdeeeeeeffeeeeeeeeedeeeeeeffeeeeeeeeeeeeddeeedddddcccccccbccccdeeeeeddddeefffffffeeddeefffeeffffeeeddddeeeeeeecdccbbcbcccdcbaabbaa87544432100";
            case "mutter0" -> "27cefeddbccccccdddcdeddddddddddddeeddeefc867bdeedcbbcbbbbccdeeeeefffffedcbcdded942211000000";
            case "nearby0" -> "0000000233469ceedb89bddeefffffda987532578889ceeeefffffec867888acdccccddddca74310000000";
            case "nearby1" -> "000000169bccbbccbba99aabbcdeffffffdbaa98888bcddcb889abbaabba9aabbbbbbcccddcaabccb976665543211000000";
            case "pounce0" -> "8ceeeeefffffffffffffffffffffffffffeec986665544332221110000";
            case "pounce1" -> "8ceeeefffffffeeffffeeeffeeeeeeeeeb988766555433321100";
            case "rage0" -> "9dfffffffffeeefffffeeefffeeeffeddeeedcccddcaaabba9889887666555555443344433222111112110000";
            case "rage1" -> "46aceeffffffffffffffffffeeeeeeeddddddcddccbaaaa9987877766665554444433333222222210000";
            case "rumble0" -> "38aceeeeeeeeeeeeeeeefeedeeeeeedeeeeddeeeeeeeedccbaa99876554310000000000000";
            case "scream0" -> "0001359dffeeeefeeeeefffffffffffeeeeeffffeefffeffffffffefffeeeeeeedccbbba99876655433211000000";
            case "snap0" -> "7befffeda76310000";
            case "snarl0" -> "01345777787879aabbaabbbccdeeeeeefffffffeeeeeeefffeeeeefeeeeeeeeeeeeeeeeefeeeeeeeeeeeeeeeeeeeedddca620";
            case "sniff0" -> "149dffd9533210000";
            case "warning0" -> "00000011223333333334567889aabbbbcbbba98889acdeefefeffffffffffffffffffffffffeeeffffeedddddcbbcccbbabbbaaaa9999887777665555544554444443333333221111100000000000000";
            default -> "";
        };
    }
    static float at(String data,float age){
        if(age<0 || age>=data.length()-1)return 0;
        int tick=(int)age;
        float a=Character.digit(data.charAt(tick),16),b=Character.digit(data.charAt(tick+1),16);
        return (a+(b-a)*(age-tick))/15;
    }
}
