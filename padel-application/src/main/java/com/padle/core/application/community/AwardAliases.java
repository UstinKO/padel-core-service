package com.padle.core.application.community;

import java.util.List;
import java.util.Locale;
import java.util.Map;

final class AwardAliases {
    private AwardAliases() {}
    private static final Map<Long,String> NAMES = Map.ofEntries(
            Map.entry(223L,"Артём Russia Artem Russia"), Map.entry(320L,"Денис Сафин Denis Safin"),
            Map.entry(165L,"Никита Засыпкин Nikita Zasypkin"), Map.entry(225L,"Тоня Tony D"),
            Map.entry(119L,"Андрей Свиридков Andrei Sviridkov"), Map.entry(522L,"Павел Ворошилов Pavel Voroshilov"),
            Map.entry(358L,"Алекс R Aleksei"), Map.entry(126L,"Оля Olya M @vesnushkaaaa"),
            Map.entry(192L,"Борис Уласевич Boris Ulasevich"), Map.entry(300L,"Дмитрий Решетников Dmitrii Reshetnikov"),
            Map.entry(208L,"Максим Гончаров Maxim Goncharov"), Map.entry(38L,"Макс Григорьев Max Grigorev"),
            Map.entry(249L,"Анна Сафина Anna Safina"),
            Map.entry(219L,"Анна Сберегайлова Аня Сберегайлова Аня Берегайлова Анна Берегайлова Anna Sberegaeva @any_pryanik"),
            Map.entry(221L,"Арина Ушакова Arina Ushakova"),
            Map.entry(169L,"Толя Толик Анатолий Костенко Anatolii Kostenko @A_Kostenko"),
            Map.entry(218L,"Владимир Повшенко Vladimir Povshenko"), Map.entry(288L,"Игорь Sportsman Igor Sportsman"),
            Map.entry(174L,"Саманта Samanta Justo Samanta Schwitzky"));
    static List<Long> matching(String query) {
        var normalized = normalize(query);
        return NAMES.entrySet().stream().filter(e -> normalize(e.getValue()).contains(normalized))
                .map(Map.Entry::getKey).sorted().toList();
    }
    static boolean matchesGuest(AwardModels.Candidate candidate,String query) {
        var names = candidate.name() + ("nikita-khvostikov".equals(candidate.guestCandidateKey())
                ? " Никита Хвостиков @XBOCTUKOB" : "");
        return normalize(names).contains(normalize(query));
    }
    private static String normalize(String value) { return value.toLowerCase(Locale.ROOT).replace('ё','е'); }
}
