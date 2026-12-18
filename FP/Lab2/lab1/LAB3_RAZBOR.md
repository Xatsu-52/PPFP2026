# Лабораторная №3. Как работает генератор паролей на Scala

**Если до защиты пять минут**, прочитай ответ ниже, пройди пример с `Aa1!` и открой раздел [Вопросы преподавателя](#questions). Если преподаватель указал на строку кода, найди имя функции через `Ctrl+F`. У каждого определения есть ссылка на исходник.

## Что сказать в начале защиты

> Программа загружает из файлов правила для паролей. Пользователь выбирает политику, может изменить её, сгенерировать пароль или проверить свой. В третьей работе я перенёс взаимодействие с внешним миром в Cats Effect. Функции, которые читают ввод, записывают файлы, получают время или используют случайность, возвращают описание действия в виде `IO`. Само приложение запускает Cats Effect через `IOApp.Simple`. Проверки, для которых достаточно аргументов, остались обычными функциями. Ожидаемые ошибки я представляю через `Either`, отсутствие значения через `Option`, а загруженные политики храню в `Ref`.

**Политика** — набор правил. Например, в [default_politic.properties](PswConfigs/default_politic.properties) длина от 4 до 16, по умолчанию 10. Нужны строчная буква, заглавная буква, цифра и спецсимвол. Повторы разрешены, но подряд может идти максимум два одинаковых символа.

## Как читать типы

| Запись | Что это значит в программе |
|---|---|
| `def f(x: Int): String` | Функция с именем `f` берёт целое число `x` и возвращает строку. В записи `def passed: Boolean` аргументов нет. |
| `String`, `Char`, `Int`, `Long`, `Boolean` | Строка, один символ, целое число, целое с большим диапазоном, логическое значение `true` или `false`. |
| `Unit` и `()` | Тип и его единственное обычное значение. После печати нам не нужны данные для дальнейших вычислений. |
| `List[A]`, `Nil`, `Set[A]` | Список, пустой список, множество уникальных элементов. Буква `A` обозначает тип элемента. |
| `(Path, PasswordPolicy)` | Пара из пути к файлу и политики. У пары `_1` даёт путь, `_2` даёт политику. Выражение `path -> policy` создаёт такую пару. |
| `Option[Int]` | `Some(10)` означает, что число есть. `None` означает, что его нет. Причина отсутствия здесь не хранится. |
| `Either[AppError, Int]` | В проекте `Right(2)` означает успех, `Left(error)` содержит причину ошибки. |
| `IO[String]` | Описание действия, которое при успешном выполнении даст строку. Такой тип возвращает чтение с клавиатуры. |
| `IO[Either[AppError, Int]]` | После выполнения действия можно получить `Right(2)` или `Left(error)`. Само действие также может завершиться исключением или быть отменено. |
| `Ref[IO, List[(Path, PasswordPolicy)]]` | Ячейка со списком пар. Чтение и изменение ячейки оформлены как действия `IO`. |
| `String => Either[AppError, A]` | Функция принимает строку и возвращает ошибку либо значение типа `A`. В `ask` её передают как аргумент. |

### Где именно выполняется действие

```scala
val message = IO.println("Привет")
val twice = message *> message
```

Создание этих значений ничего не печатает. Если вернуть `twice` из `Main.run`, среда Cats Effect выполнит оба действия и напечатает две строки. В проекте запуском занимается `IOApp.Simple`. Вручную вызывать `unsafeRunSync` внутри программы не нужно.

**Пример из проекта** — `ConsoleIO.readValue(prompt)` возвращает `IO.print(prompt) *> IO.readLine`. Сначала появляется подсказка. Затем программа ждёт ввод. Результат всей последовательности — введённая строка. Если вызвать `IO.pure(LocalDateTime.now())`, часы прочитаются сразу при вычислении аргумента. Поэтому в журнале используется `IO.delay(LocalDateTime.now())`.

### Как прочитать for и flatMap

```scala
for {
  service <- PolicyService.create()
  ui = new ConsoleUI(service)
  _ <- ui.run()
} yield ()
```

1. Стрелка `<-` связывает имя `service` с результатом действия. Для следующих шагов это уже `PolicyService`.
2. Знак `=` задаёт обычное промежуточное значение. Конструктор интерфейса сам по себе ничего не печатает.
3. `_ <-` выполняет шаг и отбрасывает его результат. `yield ()` завершает последовательность значением `Unit`.

В этой записи Scala связывает шаги через `flatMap` и `map`. Для сравнения, `readValue("Имя: ").map(_.trim)` меняет строку внутри `IO`. В `readValue("Имя: ").flatMap(name => IO.println(name))` следующий шаг сам возвращает `IO`. Поэтому `flatMap` даёт один `IO[Unit]`. При использовании `map` во втором случае получился бы `IO[IO[Unit]]`.

В `PolicyProperties.parse` похожий `for` работает с `Either`. Если поле длины содержит `abc`, шаг `integer` возвращает `Left`. Остальные зависимые шаги этого `for` пропускаются. В `for` с `IO` значение `Left` внутри успешного `IO` нужно разобрать отдельно, например через `match`.

<a id="walkthrough"></a>
## Три сценария, которые удобно показать на защите

### 1. Ввод длины и генерация

1. В главном меню нажимаю `3`. `readMenu` превращает строку в `MainCommand.GenerateDefaultPassword`.
2. `generateDefaultPassword` просит у `service.defaultPolicy` политику с именем `default_politic`. Сервис читает `Ref`.
3. `generatePassword` вызывает `askInt`. Ввожу `abc`, получаю сообщение об ошибке и повторный запрос. Нажимаю Enter без числа, выбирается `Some(10)`.
4. `PasswordService.generate` проверяет длину. Сумма минимумов равна `1 + 1 + 1 + 1 = 4`. Для длины 10 остаётся выбрать ещё 6 символов.
5. `candidate` собирает обязательные символы, добавляет остальные и перемешивает. `checkRules` проверяет итог. При неудаче создаётся новый кандидат, всего допускается до 1000 попыток.
6. При успехе интерфейс печатает пароль. В запись об успешной генерации попадают имя политики и длина.

### 2. Проверка готового пароля

В главном меню выбираю `1`, затем `default_politic` по названию и команду `4`. Проверка идёт через `ConsoleUI.checkPassword → PasswordService.check → checkRules → showCheckResult`.

| Ввод | Объяснение | Результат |
|---|---|---|
| `Aa1!` | Длина 4, есть все четыре группы, повторов и запрещённых подстрок нет. | `Right(result)`, где `result.passed == true` |
| `AAAa1!` | Все группы есть, но три `A` подряд превышают лимит 2. | `Right(result)`, где `result.passed == false` |
| `aaa` | Мало символов, недостаёт трёх групп, нарушен лимит повторов. | В отчёте сразу несколько строк с `[-]`. |

**Почему второй результат тоже Right?** Программа успешно выполнила проверку и получила отчёт. Если же передать в `check` саму политику с минимальной длиной 0, результатом будет `Left(InvalidPolicy(...))`. По таким правилам проверять нельзя.

### 3. Изменение политики

Выбираю политику, затем `3` и `1` для изменения описания. `applyEditCommand` получает текст и создаёт копию через `policy.copy(description = ...)`. Сервис проверяет копию, хранилище записывает файл, затем `loaded.update` заменяет соответствующую пару в памяти. При ошибке интерфейс продолжает работать со старой политикой.

Пример отказа без записи на диск — в стандартной политике установить минимум 12 при длине по умолчанию 10. Ввод 12 укладывается в границы от 1 до 16. Следующая проверка в `PolicyValidator` обнаружит, что 10 меньше нового минимума.

## Путеводитель по исходникам

В справочнике разобраны **все функции проекта** (71 объявление `def`) из 14 файлов, включая вложенные функции. `private` ограничивает доступ к методу. Вложенная функция видит параметры и локальные значения внешней функции, даже если их нет в её собственной сигнатуре. Для библиотечных вызовов есть [отдельный словарь](#library).

- [Main — запуск приложения](#main)
- [ConsoleIO — ввод и сообщения об ошибках](#consoleio)
- [ConsoleUI — управление меню](#consoleui)
- [PolicyService — связь файлов и состояния в памяти](#policyservice)
- [PolicyStorage — чтение и запись файлов](#policystorage)
- [PolicyProperties — перевод настроек между Properties и PasswordPolicy](#policyproperties)
- [ProjectPaths — расположение папок](#projectpaths)
- [EventLogger — журнал событий](#eventlogger)
- [PasswordPolicy — из чего состоят правила](#passwordpolicy)
- [PolicyValidator — проверка самих правил](#policyvalidator)
- [PasswordService — генерация и проверка пароля](#passwordservice)
- [ErrorMessages — перевод ошибок на русский язык](#errormessages)
- [Commands — типы команд и устройство меню](#commands)
- [Errors — типы ошибок](#errors)
- [Словарь библиотечных функций](#library)
- [Вопросы для самопроверки](#questions)

<a id="main"></a>
## Main · Запуск приложения

[Открыть Main.scala](src/main/scala/Main.scala)

`Main` расширяет `IOApp.Simple`. В этом варианте Cats Effect ожидает метод `run` с результатом `IO[Unit]`.

### `Main.run` · Запустить приложение

```scala
def run: IO[Unit]
```

- **Принимает** — Нет. Данные пользователь вводит позже через меню.
- **Возвращает** — `IO[Unit]` описывает весь сеанс программы.
- **Как работает** — Создаёт один сервис и передаёт его в конструктор интерфейса. Запускает работу интерфейса в составе общего действия.
- **Использует** — `PolicyService.create()`, `new ConsoleUI(service)`, `ui.run()` и `for`.

[К коду, строка 4](src/main/scala/Main.scala#L4)

<a id="consoleio"></a>
## ConsoleIO · Ввод и сообщения об ошибках

[Открыть ConsoleIO.scala](src/main/scala/ui/ConsoleIO.scala)

Здесь удобно разбирать тему лабораторной. Самый короткий пример эффекта — `readValue`, а повторный ввод хорошо виден в `ask`.

### `ConsoleIO.readValue` · Прочитать строку

```scala
def readValue(prompt: String): IO[String]
```

- **Принимает** — `prompt` — текст перед полем ввода.
- **Возвращает** — `IO[String]` даёт введённую строку без символов конца строки. Пробелы сохраняются.
- **Как работает** — Печатает подсказку и ждёт ввода. Пробелы в пароле могут иметь значение, поэтому здесь нет `trim`.
- **Использует** — `IO.print`, оператор `*>` и `IO.readLine`.

[К коду, строка 5](src/main/scala/ui/ConsoleIO.scala#L5)

### `ConsoleIO.showError` · Записать и показать ошибку

```scala
def showError(error: AppError): IO[Unit]
```

- **Принимает** — `error` — конкретный вариант `AppError`.
- **Возвращает** — `IO[Unit]` записывает сообщение и выводит его на экран.
- **Как работает** — Определяет уровень записи. Для журнала получает одну строку, для пользователя соединяет строки переносами.
- **Использует** — `errorLevel`, `EventLogger.log`, `ErrorMessages.logText`, `ErrorMessages.lines`, `mkString`, `IO.println`.

[К коду, строка 9](src/main/scala/ui/ConsoleIO.scala#L9)

### `ConsoleIO.ask` · Повторять вопрос до корректного ответа

```scala
private def ask[A](prompt: String)(parse: String => Either[AppError, A]): IO[A]
```

- **Принимает** — `prompt` — подсказка. `parse` — функция проверки текста. `A` обозначает тип успешного ответа, например `Int`.
- **Возвращает** — `IO[A]` даёт уже проверенное значение.
- **Как работает** — Читает строку, убирает пробелы по краям и вызывает `parse`. При `Right` возвращает значение. При `Left` показывает причину и повторяет тот же вопрос. Рекурсивный вызов находится внутри `flatMap`.
- **Использует** — `readValue`, `trim`, `match`, `IO.pure`, `showError` и рекурсия.

[К коду, строка 16](src/main/scala/ui/ConsoleIO.scala#L16)

### `ConsoleIO.readMenu` · Превратить номер пункта в команду

```scala
def readMenu[A](menu: Menu[A]): IO[A]
```

- **Принимает** — `menu` — заголовок, список пунктов и действие для нуля. `A` — тип команды конкретного меню.
- **Возвращает** — `IO[A]` даёт выбранную команду, например `MainCommand.Exit`.
- **Как работает** — Нумерует пункты с единицы. Ноль выбирает `backCommand`. Для числа от 1 до размера списка берёт элемент с индексом `number - 1`. Остальные ответы дают `UnknownMenuChoice` и повторный запрос.
- **Использует** — `zipWithIndex`, `map`, `mkString`, `ask`, `toIntOption`, `MenuItem.command`.

[К коду, строка 25](src/main/scala/ui/ConsoleIO.scala#L25)

### `ConsoleIO.askPolicyName` · Проверить имя новой политики

```scala
def askPolicyName(): IO[String]
```

- **Принимает** — Нет. Имя запрашивается у пользователя.
- **Возвращает** — `IO[String]` даёт допустимое имя без пробелов по краям.
- **Как работает** — Проверяет всю строку по шаблону `[A-Za-z0-9_-]+`. Разрешены латинские буквы, цифры, дефис и подчёркивание. Нужен хотя бы один символ. `Test_1` подходит, `Моя политика` вызовет повторный ввод.
- **Использует** — `ask`, `String.matches`, `AppError.InvalidPolicyName`.

[К коду, строка 41](src/main/scala/ui/ConsoleIO.scala#L41)

### `ConsoleIO.askInt` · Запросить целое число в диапазоне

```scala
def askInt(prompt: String, minimum: Int, maximum: Int, default: Option[Int] = None): IO[Int]
```

- **Принимает** — `prompt` — вопрос. `minimum` и `maximum` — включённые границы. `default` — значение при пустом вводе, изначально `None`.
- **Возвращает** — `IO[Int]` даёт целое число в заданных границах.
- **Как работает** — При пустой строке берёт `default`, иначе разбирает текст. Проверяет и введённое число, и значение по умолчанию. При отсутствии числа парсер выдаёт ошибку `NotAnInteger`, при выходе за границы — `IntegerOutOfRange`. `ask` повторяет вопрос.
- **Использует** — `ask`, `toIntOption`, `Some`, `None` и условие в `case`.

[К коду, строка 48](src/main/scala/ui/ConsoleIO.scala#L48)

### `ConsoleIO.askBoolean` · Получить логический ответ

```scala
def askBoolean(prompt: String): IO[Boolean]
```

- **Принимает** — `prompt` — вопрос с указанием формата.
- **Возвращает** — `IO[Boolean]` даёт `true` или `false`.
- **Как работает** — Пробует распознать логическое значение. Строка `нет` приведёт к `NotABoolean` и повторному вопросу.
- **Использует** — `ask`, `toBooleanOption`, `toRight`.

[К коду, строка 64](src/main/scala/ui/ConsoleIO.scala#L64)

### `ConsoleIO.askBlockedStrings` · Прочитать запрещённые подстроки

```scala
def askBlockedStrings(): IO[List[String]]
```

- **Принимает** — Нет. Запрашивается одна строка.
- **Возвращает** — `IO[List[String]]` даёт список непустых подстрок.
- **Как работает** — Делит текст по запятым, обрезает пробелы и убирает пустые элементы. Ввод `admin, , date` даст `List("admin", "date")`. Пустая строка даёт `Nil`.
- **Использует** — `readValue`, `map`, `split`, `toList`, `trim`, `filter`, `nonEmpty`.

[К коду, строка 68](src/main/scala/ui/ConsoleIO.scala#L68)

### `ConsoleIO.askAllowedGroups` · Выбрать группы и их минимумы

```scala
def askAllowedGroups(maximumLength: Int): IO[List[(SymbolsGroup, Int)]]
```

- **Принимает** — `maximumLength` — верхняя граница для минимума одной группы.
- **Возвращает** — `IO[List[(SymbolsGroup, Int)]]` даёт пары из группы и обязательного количества символов.
- **Как работает** — Печатает варианты, читает номера через пробел и проверяет каждый. Убирает дубликаты и сортирует номера. Для каждой группы спрашивает минимум от 0 до `maximumLength`. При вводе `3 1 3` спросит сначала про строчные буквы, потом про цифры. Сумму минимумов проверят позже.
- **Использует** — `SymbolsGroup.values`, `ask`, `forall`, `exists`, `flatten`, `distinct`, `sorted`, `traverse`, `askInt`. Ошибки выбора — `EmptyGroupSelection` и `InvalidGroupSelection`.

[К коду, строка 74](src/main/scala/ui/ConsoleIO.scala#L74)

### `ConsoleIO.errorLevel` · Выбрать уровень записи

```scala
private def errorLevel(error: AppError): String
```

- **Принимает** — `error` — ошибка приложения.
- **Возвращает** — Строку `"WARN"` или `"ERROR"`.
- **Как работает** — Ошибки выбора меню, чисел, логических значений, групп и имени относит к предупреждениям. Для остальных ошибок выбирает уровень ошибки.
- **Использует** — `match` по вариантам `AppError`. Последняя ветка `case _` охватывает остальные случаи.

[К коду, строка 99](src/main/scala/ui/ConsoleIO.scala#L99)

<a id="consoleui"></a>
## ConsoleUI · Управление меню

[Открыть ConsoleUI.scala](src/main/scala/ui/ConsoleUI.scala)

Конструктор `new ConsoleUI(service)` получает один экземпляр `PolicyService`. Поля `mainMenu`, `policyMenu`, `editMenu` содержат описания меню. Чтение начинается при выполнении `readMenu`.

### `ConsoleUI.run` · Организовать сеанс

```scala
def run(): IO[Unit]
```

- **Принимает** — Явных аргументов нет. Используется сервис из конструктора.
- **Возвращает** — `IO[Unit]` описывает работу от старта до завершения.
- **Как работает** — Пишет о запуске, загружает конфигурацию, открывает главное меню. Закрытие ввода через `EOFException` завершает сеанс спокойно. Прочие исключения превращаются в `Unexpected`. В конце предпринимается попытка записать сообщение о завершении, в том числе при отмене.
- **Использует** — `EventLogger.log`, `reloadConfiguration`, `runMainLoop`, `handleErrorWith`, `showError`, `guarantee`.

[К коду, строка 50](src/main/scala/ui/ConsoleUI.scala#L50)

### `ConsoleUI.runMainLoop` · Повторять главное меню

```scala
private def runMainLoop(): IO[Unit]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Unit]` завершается при выходе.
- **Как работает** — Читает команду и выбирает одно из четырёх действий. После него снова открывает меню. Ветка `Exit` возвращает `IO.unit`, поэтому нового запроса нет.
- **Использует** — `readMenu(mainMenu)`, `showPolicies`, `createPolicy`, `generateDefaultPassword`, `reloadConfiguration` и `>>` для отложенного повторения.

[К коду, строка 65](src/main/scala/ui/ConsoleUI.scala#L65)

### `ConsoleUI.reloadConfiguration` · Сообщить результат загрузки

```scala
private def reloadConfiguration(): IO[Unit]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Unit]` показывает количество политик или ошибку.
- **Как работает** — Вызывает сервис. В ветке `Right(count)` записывает число политик в журнал и выводит его. В ветке `Left` показывает причину и позволяет работать с меню дальше.
- **Использует** — `service.reload`, `EventLogger.log`, `IO.println`, `showError`.

[К коду, строка 75](src/main/scala/ui/ConsoleUI.scala#L75)

### `ConsoleUI.showPolicies` · Составить меню политик

```scala
private def showPolicies(): IO[Unit]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Unit]` показывает меню выбора или ошибку.
- **Как работает** — Получает пары из пути и названия. Строит для каждого пункта команду `OpenPolicy(index)`. Путь сохраняется в исходном списке. Передаёт управление вложенной функции `browse`.
- **Использует** — `service.listPolicies`, `zipWithIndex`, `MenuItem`, `Menu`, `PolicyListCommand`, `browse`, `showError`.

[К коду, строка 84](src/main/scala/ui/ConsoleUI.scala#L84)

### `showPolicies.browse` · Повторять список политик

```scala
def browse(): IO[Unit]
```

- **Принимает** — Нет. Вложена в `showPolicies` и видит `menu` и `policies`.
- **Возвращает** — `IO[Unit]` заканчивается при выборе «Назад».
- **Как работает** — При `OpenPolicy(index)` извлекает путь из пары по индексу. Открывает политику, после возврата повторяет список. При `Back` завершает этот уровень меню.
- **Использует** — `readMenu`, `policies(index)`, `openPolicy`, `>>`, `IO.unit`.

[К коду, строка 93](src/main/scala/ui/ConsoleUI.scala#L93)

### `ConsoleUI.openPolicy` · Открыть выбранную политику

```scala
private def openPolicy(path: Path): IO[Unit]
```

- **Принимает** — `path` — путь из выбранного пункта.
- **Возвращает** — `IO[Unit]` открывает меню действий или выводит ошибку.
- **Как работает** — Запрашивает политику у сервиса. В успешной ветке сохраняет связь между путём и полученными правилами, чтобы редактирование попало в нужный файл.
- **Использует** — `service.openPolicy`, `showPolicyMenu`, `showError`.

[К коду, строка 106](src/main/scala/ui/ConsoleUI.scala#L106)

### `ConsoleUI.showPolicyMenu` · Обрабатывать действия с политикой

```scala
private def showPolicyMenu(path: Path, policy: PasswordPolicy): IO[Unit]
```

- **Принимает** — `path` — путь к файлу. `policy` — текущая версия правил.
- **Возвращает** — `IO[Unit]` завершается при возврате к списку.
- **Как работает** — Можно сгенерировать пароль, показать правила, проверить пароль или изменить политику. После редактирования передаёт в следующий вызов политику, которую вернул `editPolicy`. При возврате выбирает `IO.unit`.
- **Использует** — `readMenu(policyMenu)`, `generatePassword`, `showPolicyInfo`, `checkPassword`, `editPolicy`, `flatMap`, `>>`.

[К коду, строка 113](src/main/scala/ui/ConsoleUI.scala#L113)

### `ConsoleUI.generateDefaultPassword` · Найти стандартные правила для генерации

```scala
private def generateDefaultPassword(): IO[Unit]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Unit]` запускает диалог генерации или сообщает об ошибке.
- **Как работает** — Читает политику по умолчанию. Если она найдена, вызывает тот же диалог, который используется при ручном выборе политики.
- **Использует** — `service.defaultPolicy`, `generatePassword`, `showError`.

[К коду, строка 124](src/main/scala/ui/ConsoleUI.scala#L124)

### `ConsoleUI.generatePassword` · Запросить длину и показать пароль

```scala
private def generatePassword(policy: PasswordPolicy): IO[Unit]
```

- **Принимает** — `policy` — выбранные правила.
- **Возвращает** — `IO[Unit]` выводит пароль или сообщение об ошибке.
- **Как работает** — Записывает запрос, читает длину с границами из политики и значением `Some(policy.defaultLength)`. Вызывает генератор, разбирает `Either`. При успехе сохраняет в журнале имя политики и длину, а пароль показывает в консоли.
- **Использует** — `EventLogger.log`, `askInt`, `PasswordService.generate`, `showError`, `IO.println`.

[К коду, строка 131](src/main/scala/ui/ConsoleUI.scala#L131)

### `ConsoleUI.checkPassword` · Принять готовый пароль для проверки

```scala
private def checkPassword(policy: PasswordPolicy): IO[Unit]
```

- **Принимает** — `policy` — правила для сравнения.
- **Возвращает** — `IO[Unit]` выводит отчёт или ошибку самой политики.
- **Как работает** — Читает пароль без обрезания пробелов. При наличии отчёта показывает его и записывает статус `passed` либо `failed`. При `Left` выводит причину ошибки.
- **Использует** — `readValue`, `PasswordService.check`, `showCheckResult`, `result.passed`, `EventLogger.log`, `showError`.

[К коду, строка 150](src/main/scala/ui/ConsoleUI.scala#L150)

### `ConsoleUI.showCheckResult` · Напечатать отчёт

```scala
private def showCheckResult(result: PasswordCheckResult): IO[Unit]
```

- **Принимает** — `result` — имя политики и список отдельных проверок.
- **Возвращает** — `IO[Unit]` печатает сформированный текст.
- **Как работает** — Помечает каждую успешную строку знаком `[+]`, неуспешную знаком `[-]`. Добавляет общий вывод по всем проверкам.
- **Использует** — `result.checks.map`, `check.passed`, `result.passed`, `mkString`, `IO.println`.

[К коду, строка 164](src/main/scala/ui/ConsoleUI.scala#L164)

### `ConsoleUI.createPolicy` · Собрать новую политику в диалоге

```scala
private def createPolicy(): IO[Unit]
```

- **Принимает** — Нет. Значения запрашиваются последовательно.
- **Возвращает** — `IO[Unit]` показывает результат создания.
- **Как работает** — Читает имя, описание, три длины, группы, запреты и параметры повторов и пробелов. Строит `PasswordPolicy`. После успешной записи показывает путь и перезагружает список. При ошибке сообщает причину.
- **Использует** — `askPolicyName`, `readValue`, `askInt`, `askAllowedGroups`, `askBoolean`, `askBlockedStrings`, `service.createPolicy`, `reloadConfiguration`.

[К коду, строка 178](src/main/scala/ui/ConsoleUI.scala#L178)

### `ConsoleUI.editPolicy` · Сохранить одно изменение

```scala
private def editPolicy(policy: PasswordPolicy, path: Path): IO[PasswordPolicy]
```

- **Принимает** — `policy` — исходные правила. `path` — путь к их файлу.
- **Возвращает** — `IO[PasswordPolicy]` даёт сохранённую версию либо исходную при возврате или ошибке.
- **Как работает** — Читает команду. При `Back` сразу возвращает старую политику. Иначе получает изменённую копию и просит сервис сохранить её. Выбор версии после сообщения выполняет через `as`.
- **Использует** — `readMenu(editMenu)`, `applyEditCommand`, `service.update`, `showError`, `IO.pure`, `IO.println`.

[К коду, строка 204](src/main/scala/ui/ConsoleUI.scala#L204)

### `ConsoleUI.applyEditCommand` · Создать копию с изменённым полем

```scala
private def applyEditCommand(policy: PasswordPolicy, command: PolicyEditCommand): IO[PasswordPolicy]
```

- **Принимает** — `policy` — текущие правила. `command` — выбранное свойство.
- **Возвращает** — `IO[PasswordPolicy]` даёт копию с одним изменением. Для `Back` возвращает исходное значение.
- **Как работает** — Выбирает вопрос по команде. Например, для длины по умолчанию читает число между минимумом и максимумом, затем вызывает `policy.copy(defaultLength = value)`. Запись произойдёт позже в сервисе.
- **Использует** — `match` по `PolicyEditCommand`, функции ввода из `ConsoleIO`, `map`, `copy`.

[К коду, строка 220](src/main/scala/ui/ConsoleUI.scala#L220)

### `ConsoleUI.showPolicyInfo` · Показать все правила

```scala
private def showPolicyInfo(policy: PasswordPolicy): IO[Unit]
```

- **Принимает** — `policy` — данные выбранной политики.
- **Возвращает** — `IO[Unit]` печатает описание.
- **Как работает** — Формирует строки по группам. Минимум 0 обозначает необязательную группу. Пустые списки запретов показывает словом «нет». Выводит также длины, повторы и пробелы.
- **Использует** — `map`, `mkString`, строковая подстановка, `stripMargin`, `IO.println`.

[К коду, строка 264](src/main/scala/ui/ConsoleUI.scala#L264)

<a id="policyservice"></a>
## PolicyService · Связь файлов и состояния в памяти

[Открыть PolicyService.scala](src/main/scala/data/PolicyService.scala)

В файле есть `object PolicyService` с фабрикой `create` и `class PolicyService` с остальными методами. Параметр конструктора `loaded` хранит `Ref`. Имя стандартной политики задано константой `DefaultPolicyName`.

### `PolicyService.create` · Создать сервис с пустой памятью

```scala
def create(): IO[PolicyService]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[PolicyService]` создаёт новый сервис с собственной ячейкой.
- **Как работает** — При выполнении выделяет `Ref` с пустым списком `Nil` и передаёт его в закрытый конструктор класса. Сами файлы будут прочитаны во время `reload`.
- **Использует** — `Ref.of`, `map`, `new PolicyService(_)`. Здесь `_` обозначает только что созданную ячейку.

[К коду, строка 7](src/main/scala/data/PolicyService.scala#L7)

### `PolicyService.reload` · Заменить список после успешной загрузки

```scala
def reload(): IO[Either[AppError, Int]]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Either[AppError, Int]]` даёт количество политик или ошибку.
- **Как работает** — Загружает все файлы. Проверяет, что хотя бы у одной политики поле `name` равно `default_politic`. Только после этого заменяет список. При ошибке загрузки или отсутствии стандартной политики оставляет прежний список в памяти.
- **Использует** — `PolicyStorage.loadAllPolicies`, `exists`, `loaded.set`, `as`, `DefaultPolicyNotLoaded`.

[К коду, строка 15](src/main/scala/data/PolicyService.scala#L15)

### `PolicyService.defaultPolicy` · Получить стандартную политику

```scala
def defaultPolicy: IO[Either[AppError, PasswordPolicy]]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Either[AppError, PasswordPolicy]]` даёт правила или `DefaultPolicyNotLoaded`.
- **Как работает** — Читает список в памяти, ищет пару по имени политики и извлекает второй элемент. Превращает отсутствие результата в понятную ошибку.
- **Использует** — `loaded.get`, `find`, `map(_._2)`, `toRight`.

[К коду, строка 27](src/main/scala/data/PolicyService.scala#L27)

### `PolicyService.listPolicies` · Подготовить данные для списка

```scala
def listPolicies(): IO[Either[AppError, List[(Path, String)]]]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Either[AppError, List[(Path, String)]]]` даёт пары из пути и показываемого имени либо ошибку.
- **Как работает** — Если список в памяти заполнен, использует имена из политик. Если он пуст, ищет файлы и убирает у имён суффикс `.properties`. Так можно открыть исправный файл даже при сбое общей загрузки.
- **Использует** — `loaded.get`, `PolicyStorage.listPolicyFiles`, `getFileName`, `stripSuffix`. В ветке `Nil` три `map` работают по очереди с `IO`, `Either` и `List`.

[К коду, строка 34](src/main/scala/data/PolicyService.scala#L34)

### `PolicyService.openPolicy` · Найти правила по пути

```scala
def openPolicy(path: Path): IO[Either[AppError, PasswordPolicy]]
```

- **Принимает** — `path` — путь к выбранному файлу.
- **Возвращает** — `IO[Either[AppError, PasswordPolicy]]` даёт политику либо ошибку загрузки.
- **Как работает** — Ищет совпадение по первому элементу пары. Возвращает найденную политику. Если пары нет, читает конкретный файл. При таком отдельном чтении общий список не изменяется.
- **Использует** — `loaded.get`, `find`, `Some`, `None`, `IO.pure`, `PolicyStorage.loadPolicy`.

[К коду, строка 45](src/main/scala/data/PolicyService.scala#L45)

### `PolicyService.createPolicy` · Проверить правила перед созданием файла

```scala
def createPolicy(policy: PasswordPolicy): IO[Either[AppError, Path]]
```

- **Принимает** — `policy` — новая политика, собранная в интерфейсе.
- **Возвращает** — `IO[Either[AppError, Path]]` даёт путь к созданному файлу или ошибку.
- **Как работает** — При ошибке правил сразу возвращает `InvalidPolicy` внутри `IO`. При успехе передаёт политику хранилищу. После успеха за обновление списка отвечает `ConsoleUI.createPolicy`.
- **Использует** — `PolicyValidator.validate`, `IO.pure`, `PolicyStorage.createPolicy`.

[К коду, строка 54](src/main/scala/data/PolicyService.scala#L54)

### `PolicyService.update` · Сохранить правку и обновить память

```scala
def update(policy: PasswordPolicy, path: Path): IO[Either[AppError, PasswordPolicy]]
```

- **Принимает** — `policy` — новая версия. `path` — путь исходного файла.
- **Возвращает** — `IO[Either[AppError, PasswordPolicy]]` даёт сохранённую версию либо причину отказа.
- **Как работает** — Проверяет правила. При успехе записывает файл. Только после успешной записи заменяет в списке пару с совпадающим путём, сохраняя порядок. Если такой пары в памяти нет, список останется прежним.
- **Использует** — `PolicyValidator.validate`, `PolicyStorage.savePolicy`, `loaded.update`, `List.map`, `as`.

[К коду, строка 61](src/main/scala/data/PolicyService.scala#L61)

<a id="policystorage"></a>
## PolicyStorage · Чтение и запись файлов

[Открыть PolicyStorage.scala](src/main/scala/data/PolicyStorage.scala)

Методы этого объекта работают с диском. Общая обёртка `fileOperation` откладывает операции до выполнения `IO`. Код распознавания полей находится в `PolicyProperties`.

### `PolicyStorage.configDirectory` · Найти папку с политиками

```scala
private def configDirectory: IO[Path]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Path]` даёт путь к `PswConfigs`.
- **Как работает** — Запрашивает путь относительно найденного корня проекта. Существование самой папки проверяется при работе с ней.
- **Использует** — `ProjectPaths.findDirectory("PswConfigs")`.

[К коду, строка 9](src/main/scala/data/PolicyStorage.scala#L9)

### `PolicyStorage.listPolicyFiles` · Перечислить файлы политик

```scala
def listPolicyFiles(): IO[Either[AppError, List[Path]]]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Either[AppError, List[Path]]]` даёт отсортированные пути или ошибку.
- **Как работает** — Проверяет каталог. Оставляет обычные файлы с окончанием `.properties`, кроме `application.properties`. Сортирует по имени и закрывает поток каталога. Отсутствующая папка даёт `ConfigurationDirectoryMissing`, пустой список — `NoPoliciesFound`.
- **Использует** — `configDirectory`, `fileOperation`, `Files.isDirectory`, `Files.list`, `Using.resource`, `asScala`, `filter`, `sortBy`.

[К коду, строка 11](src/main/scala/data/PolicyStorage.scala#L11)

### `PolicyStorage.loadPolicy` · Загрузить один файл

```scala
def loadPolicy(path: Path): IO[Either[AppError, PasswordPolicy]]
```

- **Принимает** — `path` — путь к файлу настроек.
- **Возвращает** — `IO[Either[AppError, PasswordPolicy]]` даёт проверенную политику или ошибку.
- **Как работает** — Проверяет файл, читает пары ключей и значений в `Properties`, закрывает входной поток, запускает разбор. Если файла нет, возвращает `ConfigurationFileMissing`. Успешную загрузку отмечает в журнале, сохраняя исходный результат.
- **Использует** — `fileOperation`, `Files.isRegularFile`, `Files.newInputStream`, `Using.resource`, `Properties.load`, `PolicyProperties.parse`, `flatTap`, `EventLogger.log`.

[К коду, строка 30](src/main/scala/data/PolicyStorage.scala#L30)

### `PolicyStorage.loadAllPolicies` · Собрать общий результат чтения

```scala
def loadAllPolicies(): IO[Either[AppError, List[(Path, PasswordPolicy)]]]
```

- **Принимает** — Нет.
- **Возвращает** — `IO[Either[AppError, List[(Path, PasswordPolicy)]]]` даёт список пар либо ошибку.
- **Как работает** — Получает пути. `files.traverse(loadPolicy)` последовательно выполняет чтения и собирает список `Either`. Затем `results.sequence` превращает список в один `Either`. При успехе соединяет пути с политиками по порядку. Ошибка одного файла исключает частичный успешный результат.
- **Использует** — `listPolicyFiles`, `traverse`, `sequence`, `zip`. Проверка наличия стандартной политики выполняется выше, в `PolicyService.reload`.

[К коду, строка 49](src/main/scala/data/PolicyStorage.scala#L49)

### `PolicyStorage.createPolicy` · Создать файл без перезаписи

```scala
def createPolicy(policy: PasswordPolicy): IO[Either[AppError, Path]]
```

- **Принимает** — `policy` — проверенная политика.
- **Возвращает** — `IO[Either[AppError, Path]]` даёт путь или ошибку создания.
- **Как работает** — Собирает путь из каталога, имени политики и расширения. Режим `CREATE_NEW` предотвращает перезапись существующего файла. Для имени `Test` получится `PswConfigs/Test.properties`.
- **Использует** — `configDirectory`, `Path.resolve`, `writePolicy`, `StandardOpenOption.CREATE_NEW`.

[К коду, строка 59](src/main/scala/data/PolicyStorage.scala#L59)

### `PolicyStorage.savePolicy` · Записать изменения по указанному пути

```scala
def savePolicy(policy: PasswordPolicy, path: Path): IO[Either[AppError, Path]]
```

- **Принимает** — `policy` — обновлённые правила. `path` — путь назначения.
- **Возвращает** — `IO[Either[AppError, Path]]` даёт путь или ошибку сохранения.
- **Как работает** — Передаёт два режима записи. `CREATE` позволяет создать пропавший файл. `TRUNCATE_EXISTING` очищает старое содержимое перед записью.
- **Использует** — `writePolicy` и два значения `StandardOpenOption`.

[К коду, строка 66](src/main/scala/data/PolicyStorage.scala#L66)

### `PolicyStorage.writePolicy` · Выполнить общую часть записи

```scala
private def writePolicy(policy: PasswordPolicy, path: Path, options: StandardOpenOption*): IO[Either[AppError, Path]]
```

- **Принимает** — `policy` — правила. `path` — файл. `options` — произвольное число режимов открытия.
- **Возвращает** — `IO[Either[AppError, Path]]` даёт путь или ошибку.
- **Как работает** — Создаёт родительские папки, открывает поток, переводит политику в `Properties` и записывает. Поток закрывается даже при исключении. При `FileAlreadyExistsException` возвращает `PolicyAlreadyExists`. В случае успеха пишет в журнал.
- **Использует** — `fileOperation`, `Files.createDirectories`, `Files.newOutputStream`, `Using.resource`, `PolicyProperties.fromPolicy`, `store`, `flatTap`, `EventLogger.log`. Запись `options*` передаёт элементы как отдельные аргументы.

[К коду, строка 70](src/main/scala/data/PolicyStorage.scala#L70)

### `PolicyStorage.fileOperation` · Отложить работу с диском и обработать исключение

```scala
private def fileOperation[A](operation: String)(action: => Either[AppError, A]): IO[Either[AppError, A]]
```

- **Принимает** — `operation` — название операции для сообщения. `action` — выражение, переданное по имени. `A` — тип успешного результата.
- **Возвращает** — `IO[Either[AppError, A]]` сохраняет обычный результат действия или возвращает `Left(IoFailure(...))` при обрабатываемом исключении.
- **Как работает** — Благодаря `=>` перед типом выражение не вычисляется при передаче. Его вычисляет `IO.blocking`. Если возникает исключение, берётся его сообщение или короткое имя класса. Уже возвращённый `Left` проходит без замены.
- **Использует** — `IO.blocking`, `handleError`, `Option(error.getMessage)`, `getOrElse`, `AppError.IoFailure`.

[К коду, строка 91](src/main/scala/data/PolicyStorage.scala#L91)

<a id="policyproperties"></a>
## PolicyProperties · Перевод настроек между Properties и PasswordPolicy

[Открыть PolicyProperties.scala](src/main/scala/data/PolicyProperties.scala)

`Properties` — объект Java с ключами и значениями. Шесть вспомогательных функций внутри `parse` видят общие `properties` и `fileName`. Сами они не открывают файлы.

### `PolicyProperties.parse` · Построить и проверить политику

```scala
def parse(properties: Properties, fileName: String): Either[AppError, PasswordPolicy]
```

- **Принимает** — `properties` — загруженные настройки. `fileName` — имя файла для сообщений.
- **Возвращает** — `Either[AppError, PasswordPolicy]` даёт проверенный объект либо ошибку поля или правил.
- **Как работает** — Читает поля, по счётчикам собирает группы и запрещённые подстроки. Убирает отключённые группы через `flatten`. Строит `PasswordPolicy` и проверяет согласованность правил. Ошибка поля прерывает последовательность `Either`.
- **Использует** — Вложенные функции ниже, `traverse`, `PasswordPolicy`, `PolicyValidator.validate`, `left.map`.

[К коду, строка 5](src/main/scala/data/PolicyProperties.scala#L5)

### `parse.invalid` · Описать ошибку поля

```scala
def invalid(key: String, reason: String): AppError
```

- **Принимает** — `key` — ключ. `reason` — причина. Имя файла берётся из `parse`.
- **Возвращает** — `AppError` конкретного вида `InvalidConfiguration`.
- **Как работает** — Собирает имя файла, ключ и пояснение в одно значение. Функции разбора затем помещают это значение в `Left`.
- **Использует** — Конструктор `AppError.InvalidConfiguration(fileName, key, reason)`.

[К коду, строка 6](src/main/scala/data/PolicyProperties.scala#L6)

### `parse.required` · Взять обязательную строку

```scala
def required(key: String): Either[AppError, String]
```

- **Принимает** — `key` — имя настройки.
- **Возвращает** — `Either[AppError, String]` даёт значение либо ошибку отсутствующего ключа.
- **Как работает** — Получает строку по ключу. `Option` превращает Java-значение `null` в `None`. Если в файле записано `blockedSymbols=`, ключ есть и результатом будет `Right("")`.
- **Использует** — `getProperty`, `Option`, `toRight`, `invalid`.

[К коду, строка 10](src/main/scala/data/PolicyProperties.scala#L10)

### `parse.integer` · Прочитать целое число

```scala
def integer(key: String): Either[AppError, Int]
```

- **Принимает** — `key` — ключ числового поля.
- **Возвращает** — `Either[AppError, Int]` даёт число либо ошибку отсутствия или формата.
- **Как работает** — Сначала получает обязательную строку. Затем пробует преобразовать её в число. Для `"10"` получит `Right(10)`, для `"ten"` — ошибку с названием поля.
- **Использует** — `required`, `flatMap`, `toIntOption`, `toRight`, `invalid`.

[К коду, строка 14](src/main/scala/data/PolicyProperties.scala#L14)

### `parse.nonNegative` · Отсеять отрицательные значения

```scala
def nonNegative(key: String): Either[AppError, Int]
```

- **Принимает** — `key` — ключ счётчика или минимума группы.
- **Возвращает** — `Either[AppError, Int]` даёт число от нуля или ошибку.
- **Как работает** — Преобразует строку в целое и проверяет условие `_ >= 0`. Ноль разрешён. Ошибка преобразования сохраняется.
- **Использует** — `integer`, `filterOrElse`, `invalid`.

[К коду, строка 20](src/main/scala/data/PolicyProperties.scala#L20)

### `parse.boolean` · Распознать логическую настройку

```scala
def boolean(key: String): Either[AppError, Boolean]
```

- **Принимает** — `key` — имя параметра, например `allowRepeat`.
- **Возвращает** — `Either[AppError, Boolean]` даёт логическое значение или ошибку.
- **Как работает** — Получает обязательную строку, распознаёт `true` или `false`. Некорректное значение превращает в ошибку с именем ключа.
- **Использует** — `required`, `flatMap`, `toBooleanOption`, `toRight`, `invalid`.

[К коду, строка 24](src/main/scala/data/PolicyProperties.scala#L24)

### `parse.readGroup` · Разобрать одну группу

```scala
def readGroup(index: Int): Either[AppError, Option[(SymbolsGroup, Int)]]
```

- **Принимает** — `index` — номер группы в файле, начиная с нуля.
- **Возвращает** — `Right(Some((group, minimum)))` для активной группы, `Right(None)` для отключённой, `Left(error)` при ошибке.
- **Как работает** — Читает `allowedGroup.i.name` и `minimum`. Ищет группу по имени. Если ключ `enabled` отсутствует, группа считается включённой. Отключённая группа с положительным минимумом даёт ошибку.
- **Использует** — `required`, `SymbolsGroup.fromName`, `nonNegative`, `containsKey`, `boolean`, `Either.cond`, `Option.when`.

[К коду, строка 30](src/main/scala/data/PolicyProperties.scala#L30)

### `PolicyProperties.fromPolicy` · Подготовить объект для записи

```scala
def fromPolicy(policy: PasswordPolicy): Properties
```

- **Принимает** — `policy` — политика в виде Scala-объекта.
- **Возвращает** — Новый `Properties` с заполненными полями.
- **Как работает** — Переводит числа и флаги в строки, объединяет символы, нумерует группы и подстроки с нуля. Сохраняет размеры списков. У сохранённых групп выставляет `enabled=true`, поскольку отключённые при чтении были отброшены. Внешней записи здесь ещё нет.
- **Использует** — `new Properties()`, `setProperty`, `toString`, `zipWithIndex`, `foreach`, `mkString`.

[К коду, строка 67](src/main/scala/data/PolicyProperties.scala#L67)

<a id="projectpaths"></a>
## ProjectPaths · Расположение папок

[Открыть ProjectPaths.scala](src/main/scala/data/ProjectPaths.scala)

Общий поиск используется и для конфигураций, и для журнала.

### `ProjectPaths.findDirectory` · Вычислить путь от корня проекта

```scala
def findDirectory(name: String): IO[Path]
```

- **Принимает** — `name` — имя папки, например `Logs` или `PswConfigs`.
- **Возвращает** — `IO[Path]` даёт абсолютный путь к запрошенной папке.
- **Как работает** — Проверяет по порядку текущую папку, вложенную `lab1` и `Lab2/lab1`. Берёт первую с файлом `build.sbt`. Если такой нет, использует текущую. Добавляет `name` к выбранному пути. Саму папку этот метод не создаёт.
- **Использует** — `IO.blocking`, `Path.of` и `toAbsolutePath`, `resolve`, `find`, `Files.isRegularFile`, `getOrElse`.

[К коду, строка 5](src/main/scala/data/ProjectPaths.scala#L5)

<a id="eventlogger"></a>
## EventLogger · Журнал событий

[Открыть EventLogger.scala](src/main/scala/data/EventLogger.scala)

В папке `Logs` каждый день используется файл с датой в имени. Формат отметки времени задаёт `timestampFormat`.

### `EventLogger.log` · Дополнить журнал

```scala
def log(level: String, message: String): IO[Unit]
```

- **Принимает** — `level` — уровень, например `INFO`. `message` — текст события.
- **Возвращает** — `IO[Unit]` описывает запись строки или вывод сообщения о сбое журнала.
- **Как работает** — Получает местное время один раз, использует его для даты файла и отметки в строке. Создаёт каталог и дописывает строку в конец файла. При сбое выводит причину в поток ошибок через `errorln`.
- **Использует** — `ProjectPaths.findDirectory`, `IO.delay`, `LocalDateTime.now`, `format`, `IO.blocking`, `Files.createDirectories`, `Files.writeString`, `CREATE`, `APPEND`, `handleErrorWith`, `Console[IO].errorln`.

[К коду, строка 11](src/main/scala/data/EventLogger.scala#L11)

<a id="passwordpolicy"></a>
## PasswordPolicy · Из чего состоят правила

[Открыть PasswordPolicy.scala](src/main/scala/domain/PasswordPolicy.scala)

`SymbolsGroup` описывает четыре группы. `LowercaseLatinLetters` содержит a–z, `UppercaseLatinLetters` содержит A–Z, `Numbers` содержит 0–9, `SpecialSymbols` содержит `! @ # $ % ^ & * ( ) _ - + =`. У каждой группы есть символы `characters` и подпись `title`. `PasswordPolicy` хранит имя, описание, три длины, пары групп с минимумами, запрещённые символы, разрешение повторов, лимит подряд, разрешение пробела и запрещённые подстроки.

### `SymbolsGroup.fromName` · Найти группу по её имени

```scala
def fromName(name: String): Option[SymbolsGroup]
```

- **Принимает** — `name` — строковое имя из настроек.
- **Возвращает** — `Option[SymbolsGroup]` даёт найденную группу либо `None`.
- **Как работает** — Сравнивает имя с точным строковым представлением каждого варианта. `"Numbers"` распознаётся, `"numbers"` не совпадает из-за регистра.
- **Использует** — `SymbolsGroup.values`, `find`, `toString`.

[К коду, строка 19](src/main/scala/domain/PasswordPolicy.scala#L19)

### `PasswordPolicy.allowedCharactersFor` · Получить символы одной группы

```scala
def allowedCharactersFor(group: SymbolsGroup): List[Char]
```

- **Принимает** — `group` — конкретная группа. Запреты берутся у текущей политики.
- **Возвращает** — `List[Char]` с уникальными разрешёнными символами этой группы.
- **Как работает** — Отфильтровывает символы, которые присутствуют в `blockedSymbols`, и убирает повторы. Проверка того, включена ли группа в политику, лежит на вызывающем коде.
- **Использует** — `group.characters`, `filterNot`, `contains`, `distinct`.

[К коду, строка 38](src/main/scala/domain/PasswordPolicy.scala#L38)

### `PasswordPolicy.availableCharacters` · Собрать общий набор символов

```scala
def availableCharacters: List[Char]
```

- **Принимает** — Явных аргументов нет. Используются поля текущей политики.
- **Возвращает** — `List[Char]` даёт все доступные уникальные символы.
- **Как работает** — Объединяет символы включённых групп. Добавляет пробел, если он разрешён и отсутствует в запретах. Убирает дубликаты. Минимум 0 у группы означает, что её символы разрешено использовать.
- **Использует** — `allowedGroups.flatMap`, `allowedCharactersFor`, `allowSpace`, `blockedSymbols`, `++`, `distinct`.

[К коду, строка 44](src/main/scala/domain/PasswordPolicy.scala#L44)

<a id="policyvalidator"></a>
## PolicyValidator · Проверка самих правил

[Открыть PolicyValidator.scala](src/main/scala/domain/PolicyValidator.scala)

Эти три функции работают только с переданной политикой. Они возвращают одну найденную причину отказа. Для отчёта о готовом пароле используется другой алгоритм.

### `PolicyValidator.validate` · Решить, пригодна ли политика

```scala
def validate(policy: PasswordPolicy): Either[PolicyValidationError, PasswordPolicy]
```

- **Принимает** — `policy` — проверяемая политика.
- **Возвращает** — `Either[PolicyValidationError, PasswordPolicy]` со сведениями об ошибке или исходной политикой.
- **Как работает** — Вызывает поиск проблемы. При `Some(problem)` добавляет имя политики и возвращает `Left`. При `None` возвращает `Right(policy)`. Правила при этом не исправляются автоматически.
- **Использует** — `findProblem`, `PolicyValidationError`, `Some`, `None`, `Left`, `Right`.

[К коду, строка 2](src/main/scala/domain/PolicyValidator.scala#L2)

### `PolicyValidator.findProblem` · Проверить основные ограничения

```scala
private def findProblem(policy: PasswordPolicy): Option[PolicyProblem]
```

- **Принимает** — `policy` — правила.
- **Возвращает** — `Option[PolicyProblem]` даёт найденное нарушение или `None`.
- **Как работает** — Проверяет минимум от 1, порядок границ и положение длины по умолчанию. Проверяет наличие групп, отсутствие повторяющихся групп и лимит подряд от 1. После этого переходит к проверке содержимого групп.
- **Использует** — `map(_._1)`, `distinct`, `groupBy`, `find`, `DuplicateGroup.apply`, `findGroupsProblem`.

[К коду, строка 9](src/main/scala/domain/PolicyValidator.scala#L9)

### `PolicyValidator.findGroupsProblem` · Сверить минимумы, запреты и запас символов

```scala
private def findGroupsProblem(policy: PasswordPolicy): Option[PolicyProblem]
```

- **Принимает** — `policy` — политика, прошедшая основные проверки.
- **Возвращает** — `Option[PolicyProblem]` с причиной отказа или `None`.
- **Как работает** — Ищет отрицательные минимумы. Сравнивает их сумму с максимальной и стандартной длиной. Ищет пересечение разрешённых символов с запрещёнными, конфликт пробела, пустые группы и завышенные минимумы. Проверяет общий набор и запас разных символов для стандартной длины при запрете повторов.
- **Использует** — `toSet`, `map(_.toLong).sum`, `flatMap`, `headOption`, `count`, `intersect`, `sorted`, `policy.availableCharacters`. Сумма считается в `Long`, чтобы несколько значений `Int` не переполнили `Int`.

[К коду, строка 36](src/main/scala/domain/PolicyValidator.scala#L36)

<a id="passwordservice"></a>
## PasswordService · Генерация и проверка пароля

[Открыть PasswordService.scala](src/main/scala/domain/PasswordService.scala)

`PasswordCheck(description, passed)` описывает одну проверку. `PasswordCheckResult(policyName, checks)` хранит имя политики и список таких проверок. Первые два метода относятся к этому отчёту. Остальные — к генератору и проверке правил.

### `PasswordCheckResult.passed` · Получить общий итог

```scala
def passed: Boolean
```

- **Принимает** — Нет. Используется список `checks` текущего отчёта.
- **Возвращает** — `Boolean` равен `true`, только если все проверки успешны.
- **Как работает** — Смотрит на поле `passed` каждого элемента. Одна неуспешная строка делает итог отрицательным.
- **Использует** — `checks.forall(_.passed)`. Первая часть обозначает весь список, `_.passed` — поле одной проверки.

[К коду, строка 8](src/main/scala/domain/PasswordService.scala#L8)

### `PasswordCheckResult.failedChecks` · Выбрать только нарушения

```scala
def failedChecks: List[PasswordCheck]
```

- **Принимает** — Нет. Используется тот же список `checks`.
- **Возвращает** — `List[PasswordCheck]` с неуспешными проверками. Если нарушений нет, результат пуст.
- **Как работает** — Отбрасывает успешные элементы. В текущем меню метод не вызывается, поскольку выводятся все пункты отчёта.
- **Использует** — `checks.filterNot(_.passed)`.

[К коду, строка 10](src/main/scala/domain/PasswordService.scala#L10)

### `PasswordService.generate` · Запустить генерацию с проверкой длины

```scala
def generate(policy: PasswordPolicy, length: Int): IO[Either[AppError, String]]
```

- **Принимает** — `policy` — выбранная политика. `length` — запрошенная длина.
- **Возвращает** — `IO[Either[AppError, String]]` даёт пароль либо ошибку.
- **Как работает** — Сначала выполняет обычную проверку длины. При отказе помещает готовый `Left` в `IO.pure`. При успехе возвращает действие случайного подбора пароля.
- **Использует** — `validateLength`, `match`, `IO.pure`, `makePassword`.

[К коду, строка 16](src/main/scala/domain/PasswordService.scala#L16)

### `PasswordService.validateLength` · Понять, выполним ли запрос по длине

```scala
private def validateLength(policy: PasswordPolicy, length: Int): Either[AppError, PasswordPolicy]
```

- **Принимает** — `policy` — правила. `length` — желаемое число символов.
- **Возвращает** — `Either[AppError, PasswordPolicy]` даёт проверенные правила либо конкретную причину отказа.
- **Как работает** — Проверяет диапазон длины, сумму обязательных символов и число доступных разных символов при запрете повторов. Затем запускает полную проверку политики. Например, из десяти цифр нельзя составить 11-значный пароль без повторов.
- **Использует** — `allowedGroups.map(_._2).sum`, `availableCharacters.size`, `LengthNotAllowed`, `RequiredCharactersAboveLength`, `NotEnoughCharactersForLength`, `PolicyValidator.validate`, `left.map`.

[К коду, строка 23](src/main/scala/domain/PasswordService.scala#L23)

### `PasswordService.makePassword` · Подобрать подходящий пароль

```scala
private def makePassword(policy: PasswordPolicy, length: Int): IO[Either[AppError, String]]
```

- **Принимает** — `policy` — проверенные правила. `length` — нужная длина.
- **Возвращает** — `IO[Either[AppError, String]]` с первым прошедшим вариантом или `PasswordGenerationFailed`.
- **Как работает** — Внутри `IO.blocking` создаёт генератор на основе `SecureRandom` и общий набор символов. По одному получает кандидатов и проверяет их. `find` останавливается на первом подходящем. Если за 1000 попыток успеха нет, возвращает ошибку. Ограничение числа попыток не доказывает, что подходящих паролей нет.
- **Использует** — `new Random(new SecureRandom())`, `Iterator.fill(MaximumAttempts)`, `candidate`, `find`, `checkRules`, `passed`, `toRight`.

[К коду, строка 38](src/main/scala/domain/PasswordService.scala#L38)

### `makePassword.choose` · Выбрать несколько случайных символов

```scala
def choose(characters: List[Char], count: Int): List[Char]
```

- **Принимает** — `characters` — доступный список. `count` — сколько символов взять. Функция внутри `makePassword` видит `policy` и `random`.
- **Возвращает** — `List[Char]` выбранных символов.
- **Как работает** — При разрешённых повторах для каждого места выбирает случайный индекс. При запрете перемешивает список и берёт первые `count` элементов. Вызывается внутри выполняемого `IO.blocking`, поэтому отдельная обёртка `IO` у этого локального метода отсутствует.
- **Использует** — `List.fill`, `random.nextInt`, обращение по индексу, `random.shuffle`, `take`.

[К коду, строка 43](src/main/scala/domain/PasswordService.scala#L43)

### `makePassword.candidate` · Собрать один пробный вариант

```scala
def candidate(): String
```

- **Принимает** — Явных аргументов нет. Внутри `makePassword` доступны `policy`, `length`, `pool` и `random`.
- **Возвращает** — `String` — один кандидат, который ещё предстоит проверить.
- **Как работает** — Для каждой группы берёт обязательный минимум. Если повторы запрещены, исключает уже использованные символы из общего списка. Добирает до нужной длины и перемешивает все символы. При следующей попытке обязательная часть тоже выбирается заново.
- **Использует** — `allowedGroups.flatMap`, `allowedCharactersFor`, `choose`, `pool.diff`, `++`, `shuffle`, `mkString`.

[К коду, строка 51](src/main/scala/domain/PasswordService.scala#L51)

### `PasswordService.check` · Проверить введённый пароль

```scala
def check(policy: PasswordPolicy, password: String): Either[AppError, PasswordCheckResult]
```

- **Принимает** — `policy` — правила. `password` — строка для проверки.
- **Возвращает** — `Either[AppError, PasswordCheckResult]` даёт ошибку политики или отчёт о пароле.
- **Как работает** — Сначала проверяет пригодность правил. Ошибку оборачивает в `AppError.InvalidPolicy`. При успехе строит отчёт, даже если пароль нарушает все ограничения.
- **Использует** — `PolicyValidator.validate`, `left.map`, `map`, `checkRules`.

[К коду, строка 69](src/main/scala/domain/PasswordService.scala#L69)

### `PasswordService.checkRules` · Построить подробный отчёт

```scala
private def checkRules(policy: PasswordPolicy, password: String): PasswordCheckResult
```

- **Принимает** — `policy` — уже проверенные правила. `password` — кандидат или строка пользователя.
- **Возвращает** — `PasswordCheckResult` с именем политики и проверками.
- **Как работает** — Проверяет длину, допустимость каждого символа, минимум каждой группы, отсутствие непустых запрещённых подстрок, уникальность при запрете повторов и предел одинаковых символов подряд. Для четырёх групп получится девять пунктов. Запрещённые подстроки сравниваются с учётом регистра.
- **Использует** — `availableCharacters.toSet`, `forall`, `allowedCharactersFor`, `count`, `exists`, `contains`, `distinct`, `withinRepeatLimit`, `PasswordCheck`.

[К коду, строка 75](src/main/scala/domain/PasswordService.scala#L75)

### `PasswordService.withinRepeatLimit` · Проверить длину одинаковых серий

```scala
private def withinRepeatLimit(password: String, maximum: Int): Boolean
```

- **Принимает** — `password` — строка. `maximum` — сколько одинаковых символов подряд допускается.
- **Возвращает** — `Boolean` сообщает, соблюдён ли лимит.
- **Как работает** — Начинает со второго символа, считая первый серией длины 1. Для пустой строки и одного символа сразу выполняется условие конца. Длину самого пароля проверяет отдельный пункт отчёта.
- **Использует** — Вложенная функция `loop(1, 1)`.

[К коду, строка 119](src/main/scala/domain/PasswordService.scala#L119)

### `withinRepeatLimit.loop` · Пройти строку по индексам

```scala
def loop(index: Int, count: Int): Boolean
```

- **Принимает** — `index` — текущая позиция. `count` — длина серии перед этой позицией. Строка и предел доступны из `withinRepeatLimit`.
- **Возвращает** — `true` при достижении конца без нарушений, `false` при превышении лимита.
- **Как работает** — Когда текущий символ отличается от предыдущего, начинает серию с 1. Если совпадает и счётчик уже равен пределу, возвращает `false`. Иначе увеличивает счётчик и индекс. Для `AAA` с лимитом 2 третья буква вызовет отказ.
- **Использует** — `password.length`, `password(index)`, сравнение с `password(index - 1)` и хвостовая рекурсия. После рекурсивного вызова вычислений нет.

[К коду, строка 120](src/main/scala/domain/PasswordService.scala#L120)

<a id="errormessages"></a>
## ErrorMessages · Перевод ошибок на русский язык

[Открыть ErrorMessages.scala](src/main/scala/ui/ErrorMessages.scala)

Объект строит текст. За показ текста и запись в журнал отвечает `ConsoleIO.showError`.

### `ErrorMessages.lines` · Подготовить сообщение пользователю

```scala
def lines(error: AppError): List[String]
```

- **Принимает** — `error` — вариант `AppError`.
- **Возвращает** — `List[String]` из одной или нескольких строк.
- **Как работает** — Выбирает шаблон для конкретной ошибки и подставляет её поля. Для `InvalidPolicy` добавляет имя политики, параметр, причину и способ исправления.
- **Использует** — `match`, распаковка `case class`, `problemDetails`, `List` и строковая подстановка.

[К коду, строка 2](src/main/scala/ui/ErrorMessages.scala#L2)

### `ErrorMessages.logText` · Собрать строку для журнала

```scala
def logText(error: AppError): String
```

- **Принимает** — `error` — та же ошибка приложения.
- **Возвращает** — `String` — единое сообщение.
- **Как работает** — Берёт строки сообщения и соединяет их разделителем из пробела, вертикальной черты и пробела. Так пояснения одного события остаются вместе.
- **Использует** — `lines`, `mkString`.

[К коду, строка 123](src/main/scala/ui/ErrorMessages.scala#L123)

### `ErrorMessages.problemDetails` · Сформулировать причину и подсказку

```scala
private def problemDetails(problem: PolicyProblem): (String, String, String)
```

- **Принимает** — `problem` — конкретное нарушение правил типа `PolicyProblem`.
- **Возвращает** — Кортеж `(String, String, String)` из имени параметра, объяснения и способа исправления.
- **Как работает** — Сопоставляет проблему с готовыми формулировками. Например, для `MaximumLengthLessThanMinimum(4, 8)` указывает параметр `maximumLength`, объясняет, что 4 меньше 8, и предлагает изменить границы.
- **Использует** — `match` по вариантам `PolicyProblem`, поля конкретных ошибок, `mkString` для перечня символов.

[К коду, строка 125](src/main/scala/ui/ErrorMessages.scala#L125)

<a id="commands"></a>
## Commands · Типы команд и устройство меню

[Открыть Commands.scala](src/main/scala/domain/Commands.scala)

В файле нет собственных `def`. `sealed trait` задаёт тип с известными вариантами. `case object` представляет команду без данных, `case class OpenPolicy(index: Int)` хранит индекс. `MenuItem[A](title, command)` связывает надпись с действием. `Menu[A](title, items, backTitle, backCommand)` хранит заголовок, пункты, подпись и команду для нуля. Общий тип `A` помогает не смешивать команды разных меню.

<a id="errors"></a>
## Errors · Типы ошибок

[Открыть Errors.scala](src/main/scala/domain/Errors.scala)

Здесь также нет собственных `def`. `PolicyProblem` описывает нарушение одного ограничения. `PolicyValidationError(policyName, problem)` добавляет имя политики. `AppError` объединяет ошибки ввода, файлов, генерации и правил. Пример вложенности — `AppError.InvalidPolicy(PolicyValidationError("Test", PolicyProblem.MinimumLengthLessThanOne(0)))`. `AppError.PolicyNotFound` объявлен и имеет текст в `ErrorMessages`, но текущие методы поиска его не создают.

<a id="library"></a>
## Словарь библиотечных функций и конструкций

В таблицах `A` и `B` обозначают типы значений. `f` — функция, `p` — условие, которое возвращает `Boolean`. У вызовов вида `список.map(f)` список тоже участвует в вычислении, хотя записан до точки.

### Cats Effect и Cats

| Вызов | Что получает и возвращает | Где применяется |
|---|---|---|
| `IO.pure(value)` | Готовое значение `A` превращает в `IO[A]`. Аргумент вычисляется сразу. | Вернуть уже найденную политику. |
| `IO.unit` | Готовое успешное `IO[Unit]` без дополнительных действий. | Выйти из меню. |
| `IO.delay(expr)` | Откладывает вычисление выражения до выполнения `IO[A]`. | Узнать время при записи события. |
| `IO.blocking(expr)` | Даёт `IO[A]` для потенциально блокирующей работы. Среда может выполнить её на потоке для таких операций. | Доступ к диску и работа с `SecureRandom`. |
| `IO.print(text)`, `IO.println(text)` | Принимают текст, дают `IO[Unit]`. Второй вызов добавляет конец строки. | Подсказка перед вводом и вывод результатов. |
| `IO.readLine` | Без аргументов даёт `IO[String]`. | Получить текст пользователя. |
| `Console[IO].errorln(text)` | Текст превращается в `IO[Unit]` для вывода в стандартный поток ошибок. | Сообщить о сбое журнала. |
| `io.map(f)` | Если `io` даёт `A`, а `f` превращает `A` в `B`, итог имеет тип `IO[B]`. | Убрать пробелы у введённого описания. |
| `io.flatMap(f)` | Функция `A => IO[B]` выбирает следующее действие. Итог — `IO[B]`. | Выбрать действие по введённой команде. |
| `io.flatTap(f)` | Выполняет дополнительное действие `A => IO[B]`. При его успехе сохраняет исходное `A` в `IO[A]`. | Отметить загрузку в журнале и вернуть политику. |
| `io.as(value)` | Выполняет исходное действие и подставляет другое значение при успехе. | `showError(error).as(policy)` показывает ошибку и отдаёт старую политику. |
| `first *> second` | Последовательно выполняет два действия. Сохраняет результат второго. | Сначала напечатать вопрос, затем прочитать строку. |
| `first >> second` | Возвращает результат второго действия. Правое выражение вычисляется по имени, после успеха первого шага. | `showPolicies() >> runMainLoop()` откладывает построение следующего шага меню. |
| `handleError(f)` | Функция `Throwable => A` заменяет ошибку выполнения обычным значением. | Исключение из файловой операции становится `Left(IoFailure(...))`. |
| `handleErrorWith(f)` | Функция `Throwable => IO[A]` выбирает новое действие после ошибки выполнения. | Показать ошибку журнала или завершиться при закрытии ввода. |
| `io.guarantee(last)` | Принимает завершающее действие `IO[Unit]`. Запускает его при успехе, ошибке и отмене. | Записать завершение программы. |
| `Ref.of[IO, A](initial)` | Начальное значение превращает в действие `IO[Ref[IO, A]]`, создающее ячейку. | Создать хранилище загруженных политик. |
| `ref.get`, `ref.set(value)`, `ref.update(f)` | Получить `IO[A]`, записать значение или атомарно преобразовать его функцией `A => A`. Две записи дают `IO[Unit]`. | Прочитать список, заменить все политики либо обновить одну. |
| `list.traverse(f)` | С `f: A => IO[B]` даёт `IO[List[B]]`. С `A => Either[E, B]` даёт `Either[E, List[B]]`. | Последовательно опросить группы или собрать проверенные поля. |
| `results.sequence` | Для списка `Either[E, A]` даёт `Either[E, List[A]]`. При наличии ошибки сохраняет первый `Left` по порядку. | Собрать единый итог чтения файлов. |

**Разбор сложной строки из `loadAllPolicies`**. Пусть в папке два файла. После `files.traverse(loadPolicy)` внутри `IO` будет список с двумя результатами. Если второй оказался `Left(error)`, вызов `results.sequence` вернёт `Left(error)`. Затем `.map(policies => files.zip(policies))` пропустит сборку пар. При этом оба чтения уже выполнялись. Причина в том, что `Left` был значением внутри успешно выполненного действия `IO`.

### Option, Either и синтаксис Scala

| Запись | Смысл и результат |
|---|---|
| `Option(value)`, `Some(value)`, `None` | Первая запись превращает `null` в отсутствие значения. `Some` хранит значение, `None` обозначает отсутствие. |
| `Option.when(condition)(value)` | При истинном условии даёт `Some(value)`, иначе `None`. Так пропускается отключённая группа. |
| `option.getOrElse(default)` | Берёт значение или вычисляет запасной вариант. Результат уже без `Option`. |
| `option.toRight(error)` | Получает `Right(value)` из `Some(value)`, а из `None` получает `Left(error)`. |
| `Right(value)`, `Left(error)` | Конструируют один из двух вариантов `Either`. Эта программа использует правый для успеха, левый для ошибки. |
| `Either.cond(test, success, failure)` | При истине даёт `Right(success)`, иначе `Left(failure)`. |
| `either.map(f)`, `option.map(f)` | Изменяют значение внутри `Right` или `Some`. `Left` или `None` передаются дальше. |
| `either.flatMap(f)` | Для `Right(a)` вызывает `f(a)`, которая снова даёт `Either`. Для `Left` пропускает вызов. |
| `either.left.map(f)` | Меняет только ошибку. Например, делает из `PolicyValidationError` значение `AppError.InvalidPolicy`. |
| `either.filterOrElse(p, error)` | Сохраняет подходящее правое значение. Неподходящее заменяет на `Left(error)`. Исходный `Left` сохраняет. |
| `match`, `case`, `case _` | Выбирают ветку по форме значения. Например, `case Right(policy)` извлекает политику. Последний шаблон подходит для любого остатка. |
| `x => x.name`, `_.name` | Две записи функции, получающей объект и возвращающей его поле `name`. |
| `action: => A` | Параметр передаётся по имени. Выражение вычисляется при обращении к `action`. Это отличается от `String => A`, где аргументом служит функция. |
| `case class`, `apply`, `copy` | Класс данных получает метод создания через объект-компаньон и метод копирования. `policy.copy(description = text)` создаёт новую политику, сохраняя остальные поля. |
| `enum`, `values`, `sealed trait` | Перечисление задаёт варианты. `SymbolsGroup.values` даёт их массив. Закрытый базовый тип ограничивает место объявления прямых наследников, что помогает проверять полноту `match`. |
| `import cats.syntax.all.*` | Делает доступными методы Cats, например `traverse` и `sequence`, для подходящих типов. |
| `0 until count` | Диапазон индексов от 0 до `count - 1`. Для `count = 3` это 0, 1, 2. |
| `'a' to 'z'` | Диапазон с обеими границами. Из него получается список строчных букв. |

### Списки, строки и случайный выбор

| Вызов | Что принимает и что даёт |
|---|---|
| `map(f)`, `flatMap(f)`, `flatten` | `map` даёт результат на каждый элемент. `flatMap` объединяет полученные последовательности. `flatten` снимает один уровень вложенности, например из списка `Option` оставляет содержимое `Some`. |
| `filter(p)`, `filterNot(p)` | Оставляют элементы, для которых условие истинно или ложно соответственно. |
| `find(p)`, `headOption` | Ищут первый подходящий или просто первый элемент. Результат — `Option`. |
| `forall(p)`, `exists(p)`, `count(p)` | Проверяют все элементы, наличие хотя бы одного совпадения или считают совпадения. Первые два дают `Boolean`, последний — `Int`. |
| `contains(x)` | Для списка и множества проверяет наличие элемента. Для строки проверяет вхождение подстроки. |
| `length`, `size`, `isEmpty`, `nonEmpty` | Число элементов или логический ответ о пустоте и непустоте. |
| `list(i)`, `password(i)`, `take(n)` | Доступ по индексу с нуля даёт один элемент или символ. `take` даёт до `n` первых элементов. |
| `distinct`, `toSet`, `toList` | Убирают дубликаты с сохранением первого появления, строят множество, строят список. |
| `xs ++ ys`, `xs.diff(ys)`, `a.intersect(b)` | Объединение последовательностей по порядку, вычитание вхождений, пересечение множеств. |
| `zip`, `zipWithIndex` | Соединяют два набора по позициям или каждый элемент с его индексом от 0. |
| `groupBy(f)`, `sorted`, `sortBy(f)` | Группировка по вычисленному ключу, сортировка по самому значению, сортировка по вычисленному ключу. |
| `sum`, `toLong`, `Int.MaxValue` | Сумма чисел, перевод в `Long`, наибольшее значение `Int`. |
| `foreach(f)` | Вызывает функцию для каждого элемента, итог — `Unit`. В `fromPolicy` заполняет локальный объект `Properties`. |
| `List.fill(n)(expr)`, `Iterator.fill(n)(expr)` | Список сразу вычисляет выражение `n` раз. Итератор делает это по запросу, поэтому `find` может завершить генерацию раньше. |
| `trim`, `split(pattern)`, `mkString(separator)` | Убирают крайние пробелы, делят строку по шаблону, собирают элементы в строку с разделителем. `mkString` без аргументов склеивает вплотную. |
| `toIntOption`, `toBooleanOption` | Преобразуют строку в `Option[Int]` или `Option[Boolean]`. При неверном формате дают `None`. |
| `matches(pattern)`, `endsWith(suffix)`, `stripSuffix(suffix)` | Проверяют совпадение со всем шаблоном, проверяют окончание, убирают указанный суффикс при его наличии. |
| `toString`, `stripMargin`, `s"...$name"` | Получают текстовое представление, убирают отступ до маркера в многострочном тексте, подставляют значение имени в строку. |
| `new SecureRandom()`, `new Random(...)` | Создают источник случайности Java и обёртку Scala над ним, через которую вызываются `nextInt` и `shuffle`. |
| `random.nextInt(n)`, `random.shuffle(xs)` | При положительном `n` выбирают целое от 0 до `n - 1` или возвращают элементы в перемешанном порядке. |

### Java и работа с файлами

| Вызов | Назначение и результат |
|---|---|
| `Path.of(text)`, `toAbsolutePath`, `resolve(name)` | Создают путь, получают абсолютный путь и присоединяют имя. Результат каждого шага имеет тип `Path`. |
| `getFileName`, `getParent` | Получают последнюю часть пути и путь к родительской папке. |
| `Files.isRegularFile(path)`, `Files.isDirectory(path)` | Уточняют, является ли путь обычным файлом или каталогом. Результат — `Boolean`. |
| `Files.list(path)`, `iterator()`, `asScala` | Открывают поток элементов каталога, получают итератор Java и представляют его как итератор Scala. |
| `Using.resource(resource)(f)` | Передаёт ресурс функции `f`, закрывает его и возвращает результат функции при успехе. Закрытие выполняется и при исключении. |
| `Files.createDirectories(path)` | Создаёт недостающие каталоги и возвращает путь. |
| `Files.newInputStream(path)`, `Files.newOutputStream(path, options*)` | Открывают поток байтов для чтения или записи с заданными режимами. |
| `new Properties()`, `load(input)`, `store(output, text)` | Создают таблицу настроек, загружают в неё данные, записывают её в выходной поток с заголовком. Последние два вызова дают `Unit` в Scala. |
| `getProperty(key)`, `containsKey(key)`, `setProperty(key, value)` | Читают строку или `null`, проверяют наличие ключа, устанавливают строковое значение. Предыдущее значение из `setProperty` в проекте игнорируется. |
| `Files.writeString(path, text, CREATE, APPEND)` | Добавляет текст в конец файла, при необходимости создаёт файл и возвращает путь. |
| `LocalDateTime.now()`, `toLocalDate`, `DateTimeFormatter.ofPattern(pattern)`, `format(formatter)` | Получают местную дату со временем, выделяют дату, создают формат и формируют строку времени. |
| `getMessage`, `getClass.getSimpleName` | Дают текст исключения и короткое имя его класса. Второе подходит как запасной вариант, если у исключения нет сообщения. |

<a id="questions"></a>
## Вопросы преподавателя и короткие ответы

**1. Что конкретно изменилось в лабораторной №3?**

Я перенёс консоль, чтение и запись файлов, журнал, часы и случайную генерацию в действия `IO`. Загруженные политики храню в `Ref`. Для демонстрации могу открыть `readValue`, `fileOperation` и `Main.run`.

**2. В чём разница между чистой функцией и эффектом?**

Для `withinRepeatLimit("AAA", 2)` ответ всегда `false`. Он зависит только от аргументов. При чтении строки пользователь каждый раз может ввести другой текст. Этот шаг я описываю через `IO.readLine`.

**3. Почему осталось столько Either? Разве IO не обрабатывает ошибки?**

`Either` позволяет назвать ожидаемую причину отказа и показать её пользователю. `IO` описывает выполнение действия, которое само может завершиться исключением. Например, `fileOperation` обрабатывает исключение при записи и возвращает `Left(IoFailure(...))`. Обычный `Left` обрабатывается через `match`.

**4. Как объяснить Ref за одно предложение?**

Это ячейка, у которой чтение и изменение возвращают действия `IO`, а `update` атомарно меняет хранимое значение. Запись файла и изменение `Ref` остаются двумя отдельными шагами.

**5. Зачем одновременно проверять политику и пароль?**

Политика может сама себе противоречить, например требовать минимум 12 символов при максимуме 8. Сначала проверяю согласованность правил. Дальше проверяю конкретную строку и показываю все нарушения.

**6. Чем отличаются разрешение повторов и максимум подряд?**

`allowRepeat = false` запрещает второй такой же символ в любой позиции. `maximumRepeat` ограничивает соседние совпадения. Строка `aba` содержит две буквы `a`, но самая длинная серия равна 1.

**7. Почему choose и candidate возвращают обычные значения, если внутри случайность?**

Они локальные и вызываются только внутри тела `IO.blocking` в `makePassword`. Сами помощники используют случайность. Отложено выполнение всего блока, включая создание генератора и вызовы этих функций.

**8. Почему программа не зависает навсегда при подборе сложного пароля?**

Есть предел `MaximumAttempts = 1000`. Когда очередной кандидат проходит проверку, `find` останавливается. Если все кандидаты отклонены, пользователь получает `PasswordGenerationFailed`.

**9. Где используется функциональный подход помимо IO?**

Команды и ошибки представлены отдельными типами, варианты разбираются через `match`. Политика редактируется через `copy`, исходный объект сохраняется. Обход коллекций выполнен через `map`, `filter`, `traverse` и другие операции. Меню повторяется через отложенный рекурсивный вызов.

**10. Какие особенности реализации стоит знать?**

- Если символ входит в разрешённую группу и одновременно указан в `blockedSymbols`, валидатор возвращает `AllowedCharacterBlocked`. Хотя `allowedCharactersFor` умеет исключать отдельные символы, такая политика не пройдёт проверку.
- Валидатор сравнивает минимум группы с количеством разных доступных символов даже при `allowRepeat = true`.
- Если файл изменили вручную после успешной загрузки, для обновления данных в памяти нужно выбрать пункт `4` главного меню.
- Журнал сообщает о сбое записи через стандартный поток ошибок. Функция `guarantee` обеспечивает попытку завершающей записи, но доступность диска зависит от окружения.

## Самопроверка перед защитой

Попробуй ответить без подсказки, затем перейди к нужному разделу.

1. Что вернёт `askInt` при пустом вводе с `Some(10)` и без значения по умолчанию? [Ввод](#consoleio)
2. Какой метод переводит `Properties` в правила, а какой делает обратное? [Настройки](#policyproperties)
3. Почему три символа `A` подряд нарушают стандартную политику? [Проверка](#passwordservice)
4. Где хранится предыдущий список, если перезагрузка завершилась ошибкой? [Сервис](#policyservice)
5. Какие методы вызываются от нажатия `3` в главном меню до вывода пароля? [Примеры](#walkthrough)
