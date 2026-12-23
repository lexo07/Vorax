package io.github.lexlavelock.vorax;

// Measured by jaw.py from the shipped recordings. One hex digit per game tick.
final class VoiceLevels {
    static String forClip(String path){
        return switch(path){
            case "breath0" -> "13578accdefeeeeeddedb97410";
            case "breath1" -> "013479ceffedddccccccbbbbbbbaa8520";
            case "cast0" -> "5adefffdaa8775200000";
            case "chase_1" -> "7accddeffffffeeeeeeeeddeeeeeedddeeeeeeeddccddddddddddeedeeeeefefffffffffefffedc97776544443222111110000000000000000000000000000000000000000000";
            case "chase_2" -> "7bccccddeeeeeeeeeeeeeeeefffeffffffffffffeeefeeeeeeffffffffffffefffffeefffeeeeeca8655544332221111000000000000000000000000000000000000000000000";
            case "chase_3" -> "8ceeeefffffffffeeeeeeeeefeeeeeefffeeeeeeefeeeefffeeeefffefeeeeffffefefeeeeeddcba7654433322211100000000000000000000000000000000000000000000000";
            case "chase_4" -> "8ceeeeeeeeeeeeffeeeeeeefffffffffeeefeeefffffeeeeefffffeeffefffffeeeeeeeefeedcbba7544333222111000000000000000000000000000000000000000000000000";
            case "cry0" -> "7bddddddeeddeeddeedeeeeeeeeeffffffeeeffeedb9988766654333222211000000000";
            case "cry1" -> "8ceeefffffeeeefffffffeffeffffffeeeeeffffeeedcb9754443332221100000000000000000";
            case "death0" -> "9deedeeedddddddddddeeeeeeedeeeeffffffeeeeeeeeeddcdddccccccbba999988776766555554444443333322222111000000000000";
            case "echo0" -> "0001248acdddeeeeeeeefffffffffffffffffffeddddccb87532110000000";
            case "grip0" -> "00000000112359cdeefffffffffeeffffffeddcbba8520";
            case "grip1" -> "00001358abccddcdeffffffffeeedddeddcbbbaa986520";
            case "grip2" -> "000000000000012258ceffffffffffeeddeeeeeeeedcccb850";
            case "grip3" -> "000001247acdeeeefffffefeeeedddcbbabbbaaaa99988765310";
            case "growling0" -> "013579acdddddcddccbaba998776767686899a9bbcbaccefffffffeedcddddddddcccbbbbbb9a98866667643433100000000000000000000";
            case "hurt0" -> "6fbb8520";
            case "lurking0" -> "0000001368aaaabcbbbbbbceeeeeffecbbcddddddddddccbbabcddeeeeeeeeeeedbaaabbbccccdeeffeeefedeeeeedeeedddddedccccbbba9998776655444444444322210000";
            case "lurking1" -> "369bddddddeefeddddeeeeeeeeeffffeeeeeeeeedddddddddccccbbbccbbbbbbccdeedddccdddeefffffeddddefffeeffffeeddcccddeddddccbbbabbbbccba9aaaa986443331000";
            case "mutter0" -> "17ceeedcbbbbbbccdccdeddccccddddddeeeeefec867acdedcbbbbaaabcddeeeeeffeeddbacdddc842111000000";
            case "nearby0" -> "0000000233459cefdb89bdddeeffffda887432577879bdedeefffedb8667889cdcbcccddcca64310000000";
            case "nearby1" -> "000000158abbaabbba9889aaabdefffffecb9988878acccba878aaaaaaa9899aaabbbbbbccbaabbba876555443211000000";
            case "pounce0" -> "7ceeeffffffffefffffffffffffffffeeeddb875555433222111100000";
            case "pounce1" -> "8ceeeefffffffeeefffeeeffeeeeeeeeda876655444332211000";
            case "rage0" -> "9dfffffeeffeeeeffffeeeffeeeefedcccddcbabbba9899987777766554443344332233322111110011100000";
            case "rage1" -> "358aceefffffffffffffffffedddddcccbcbbbbbba988888766666554444433333222222211111100000";
            case "rumble0" -> "369bdddcdddeeeededeedcccdddeddcddedcccddddcccbba98887654333210000000000000";
            case "scream0" -> "0001248cefeeeeeeeeeeeeefffffffeeeeefffeffeeffeeffffffeefffeeeeeedcbbaa9988765544332110000000";
            case "snap0" -> "59ceffec854210000";
            case "snarl0" -> "012346666667688999999aabbcdedddefffffffeeeeeeefffeeeeefeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeddccb9520";
            case "sniff0" -> "149defc9432210000";
            case "warning0" -> "00000001122222222333456678999aaaaaa99877789accdeeeeefffffffffffffffffffeeeeeeeeeedddcbbbbbaaabaa9999999988888776666554444443443333332222222211110000000000000000";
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
