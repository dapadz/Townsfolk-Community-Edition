# Сборка Townsfolk Community Edition

[Руководство](../README.ru.md) · [English](building.md) · [Участие в проекте](../../CONTRIBUTING.ru.md)

**2.0.1 — The City Watch** рассчитана на Minecraft 1.21.1. Используйте JDK 21 и [Gradle Wrapper 9.2.1](../../gradle/wrapper/gradle-wrapper.properties) из репозитория. Версии мода, Minecraft и NeoForge 21.1.268 заданы в [gradle.properties](../../gradle.properties). В [сценарии сборки](../../build.gradle) определены параметры запуска и упаковки.

## Сборка из исходников

Выполняйте команды в корне проекта. В Windows PowerShell вместо `./gradlew` используйте `.\gradlew.bat`. Если на macOS установлено несколько JDK, сначала выберите Java 21 для текущего сеанса.

```sh
export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
export PATH="$JAVA_HOME/bin:$PATH"
```

```sh
./gradlew --version
./gradlew build javadoc reviewSources --warning-mode all
```

Убедитесь, что Gradle показывает Java 21. При первом запуске загружаются плагины, зависимости и ресурсы игры. Когда все нужные файлы окажутся в кеше, можно добавить `--offline`. Компилятор Java считает предупреждения исходного кода ошибками. Исключения касаются путей, файлов классов зависимостей и обработки аннотаций. Javadoc проверяет ссылки и разметку.

| Результат | Расположение |
| --- | --- |
| Мод для клиента и сервера | `build/libs/townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar` |
| Архив исходников для проверки | `build/distributions/townsfolk-ce-2.0.1-review-sources.zip` |
| Отчёт JUnit | `build/reports/tests/test/index.html` |
| Документация API | `build/docs/javadoc/index.html` |

Задача `build` запускает JUnit и проверяет форматирование Java. [Сервер GameTest и графические клиенты](testing.ru.md) запускаются отдельно. Задача `clean` удаляет каталог `build/` вместе с тестовыми мирами, снимками экрана, журналами и локальными файлами для проверки совместимости. Храните оригиналы файлов и ценные сохранения отдельно.

## Проверка файлов выпуска

Следующие команды используют JDK и `unzip`. Они показывают содержимое JAR, выводят метаданные и проверяют целостность ZIP.

```sh
jar tf build/libs/townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar
unzip -p build/libs/townsfolk-ce-2.0.1-mc1.21.1-neoforge.jar META-INF/neoforge.mods.toml
unzip -tq build/distributions/townsfolk-ce-2.0.1-review-sources.zip
```

1. Сверьте в метаданных `townsfolk`, `Townsfolk Community Edition`, `2.0.1` и Eli. Убедитесь в наличии `META-INF/LICENSE` и `META-INF/NOTICE`. Проверьте отсутствие классов GameTest и исходного JAR оригинального мода.
2. Проверьте состав ZIP. Задача `reviewSources` собирает по списку исходники, ресурсы, Gradle Wrapper, документацию, инструменты разработки и шаблоны GitHub. JAR для Gradle Wrapper должен находиться в `gradle/wrapper/`. Проверьте, все ли исходники на месте и нет ли случайно попавших в архив локальных файлов.
3. Распакуйте ZIP в пустой каталог, повторите там сборку и [тесты](testing.ru.md). Сравните оба комплекта архивов с помощью `shasum -a 256` или `Get-FileHash` в PowerShell. Перед передачей файлов выясните причину расхождений.

Перед публикацией ознакомьтесь с [происхождением исходного кода](provenance.ru.md). Проверьте историю существующего репозитория отдельно от архива.

[Версии](versioning.ru.md) · [Совместимость](../reference/compatibility.ru.md) · [Перенос сохранений](../migration/2.0.0.ru.md)

## Сайт

[Сценарий Pages](../../.github/workflows/pages.yml) собирает русскую и английскую версии из [шаблонов и переводов](../../website), данных выпуска и [игровых справочников](../reference/professions.ru.md). Для предпросмотра достаточно Python 3.9 или новее. Шрифты и игровые ресурсы хранятся в проекте.

```sh
python3 -B tools/generate_reference.py --check
python3 -B -m unittest discover -s tools
python3 -B tools/build_site.py
python3 -m http.server 8000 --bind 127.0.0.1 --directory build/site
```

Откройте [русскую](http://127.0.0.1:8000/ru/) или [английскую](http://127.0.0.1:8000/) версию. При каждой сборке генератор заново создаёт каталог `build/site/`, проверяет локальные ссылки, якоря, каталоги, переключение языка, метаданные и карту сайта. Редактируйте исходники в `website/`. Готовые страницы в Git добавлять не нужно.

В **Settings → Pages** выберите источник **GitHub Actions**. В pull request выполняется проверка. После отправки изменений в `main` или ручного запуска из `main` проверенные страницы публикуются. Имя репозитория входит в [адрес сайта](https://dapadz.github.io/Townsfolk-Community-Edition/). Перед заменой ссылки в About проверьте, что сайт открывается после первой публикации.

На главной странице кнопка скачивания ведёт к последнему выпуску. На странице установки есть прямые ссылки для версии из `gradle.properties`. При подготовке нового релиза сверьте описание, сравнения и числа на обоих языках. После публикации тега проверьте ссылки на JAR и SHA-256.
