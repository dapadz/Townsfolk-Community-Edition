package com.eli.townsfolk.entity;

import net.minecraft.util.RandomSource;

/** Provides Russian personal names for residents. */
public final class RussianNames {
    private RussianNames() {}

    private static final String[] MEN =
            "Иван Алексей Александр Андрей Артём Борис Василий Виктор Владимир Георгий Григорий Даниил Дмитрий Евгений Егор Захар Илья Кирилл Константин Лев Леонид Максим Марк Матвей Михаил Никита Николай Олег Павел Пётр Роман Семён Сергей Степан Тимофей Фёдор Юрий Яков Ярослав Антон"
                    .split(" ");
    private static final String[] WOMEN =
            "Анна Анастасия Александра Алёна Алина Вера Валентина Валерия Василиса Виктория Галина Дарья Евгения Екатерина Елена Елизавета Зоя Ирина Кира Ксения Лариса Любовь Людмила Маргарита Марина Мария Надежда Наталья Нина Оксана Ольга Полина Раиса Светлана Софья Таисия Тамара Татьяна Ульяна Юлия"
                    .split(" ");
    private static final String[] FAMILIES =
            "Иванов Петров Соколов Смирнов Волков Кузнецов Попов Васильев Новиков Морозов Фёдоров Орлов Макаров Захаров Егоров Андреев Николаев Павлов Семёнов Голубев Воробьёв Козлов Лебедев Соловьёв Степанов Белов Громов Ершов Тихонов Зайцев Мельников Медведев Романов Гусев Фролов Быков Калинин Крылов Комаров Фомин"
                    .split(" ");
    private static final String[] FOREIGN_MEN =
            "Адам Артур Бенджамин Вильям Генри Джеймс Джек Джон Дэвид Итан Кевин Леон Лукас Майкл Натан Оливер Оскар Патрик Роберт Сэм Томас Филипп Чарли Эдвард Эрик Юлиан"
                    .split(" ");
    private static final String[] FOREIGN_WOMEN =
            "Алиса Амелия Белла Грейс Джейн Джессика Диана Изабелла Клара Лили Луна Меган Мелисса Миа Николь Оливия Рэйчел Сара Скарлетт Стейси Сьюзан Ханна Хлоя Шарлотта Эмма Эмили"
                    .split(" ");
    private static final String[] FOREIGN_FAMILIES =
            "Смит Браун Миллер Уилсон Тейлор Кларк Морган Уокер Харпер Брукс Рид Паркер Купер Беннет Фостер Хилл Мартин Росс Хейз Шнайдер Мейер Фишер Дюпон Моро Ривера Сильва"
                    .split(" ");

    public static String first(RandomSource random, boolean female) {
        String[] a =
                random.nextBoolean()
                        ? (female ? WOMEN : MEN)
                        : (female ? FOREIGN_WOMEN : FOREIGN_MEN);
        return a[random.nextInt(a.length)];
    }

    public static String surname(RandomSource random) {
        String[] a = random.nextBoolean() ? FAMILIES : FOREIGN_FAMILIES;
        return a[random.nextInt(a.length)];
    }

    public static String migrateFirst(String name, boolean female) {
        String[] old = female ? TownsfolkEntity.FEMALE_NAMES : TownsfolkEntity.MALE_NAMES;
        String[] next = female ? WOMEN : MEN;
        for (int i = 0; i < old.length; i++) if (old[i].equals(name)) return next[i % next.length];
        return name;
    }

    public static String migrateFull(String name, boolean female) {
        int split = name.indexOf(' ');
        if (split < 0) return migrateFirst(name, female);
        return migrateFirst(name.substring(0, split), female)
                + " "
                + surnameFor(migrateSurname(name.substring(split + 1)), female);
    }

    public static String migrateSurname(String name) {
        for (int i = 0; i < TownsfolkEntity.SURNAMES.length; i++)
            if (TownsfolkEntity.SURNAMES[i].equals(name)) return FAMILIES[i % FAMILIES.length];
        return name;
    }

    public static String surnameFor(String name, boolean female) {
        for (String base : FAMILIES)
            if (base.equals(name) || (base + "а").equals(name)) return female ? base + "а" : base;
        return name;
    }
}
