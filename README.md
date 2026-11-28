<p align="center"><img src="icon.png" width="160" alt="RAMPANT icon"></p>

# RAMPANT

A Mindustry mod that makes the enemy AI **much smarter** — and lets it **learn** as the game goes on. It starts out like the usual enemy and unlocks new tactics one by one. It adds no content and does not change wave composition: only the way AI units think.

[По-русски ↓](#по-русски)

## Tactics

At ×1 learning speed every wave gives 100 experience.

| Experience | What the enemy learns |
|---:|---|
| 200 | Flyers pick less defended targets and fly around anti-air turrets. |
| 300 | Ground units march around turrets. Turrets without ammo or power are not counted as a threat. |
| 400 | Units gather into squads before a line of fire and attack together. |
| 500 | Units with healing, shield or boost auras stay close to strong allies. |
| 600 | When someone breaks into your base, other squads join the breach. |
| 700 | Places where many of its units recently died become less attractive for a while. |
| 800 | Squads retreat from heavy losses or stronger units, preferably under their own turrets. |
| 900 | Long-range units (weapon range of 27.5 tiles or more, fragments help too) shell turrets while staying out of their reach. |
| 950 | Slow charged weapons (the Corvus in the base game) standing close to each other hold fire and shoot in volleys. |
| 1000 | Units that can boost fly over walls of fire, water and walls. |
| 1200 | Carriers airlift ground units (spiders first) and drop them near the target, or earlier if badly damaged. |
| 1400 | Pincers: a few cheap units make noise on the usual road while the main force comes from another side. |
| 1500 | Units spread out under turrets with splash damage. |
| 1600 | Raids against empty turrets, power, ammo supply or your busiest production. |
| 1700 | Bait: tough units wait at the edge of a slow heavy turret while cheap ones draw its shot. |

Rules look at unit and turret stats rather than names, so map patches and modded units are handled too (not every combination has been tried).

## How fast it learns

`campaign difficulty × sector threat × players × sector retries`, capped at ×3.

- **Campaign difficulty:** ×0.25 (casual) to ×2 (eradication). Outside the campaign it is set in the mod settings.
- **Sector threat:** ×0.8 to ×1.3.
- **Players:** +25% for each player after the first, up to ×2.
- **Retries** (by default depends on difficulty): below Hard the enemy goes easier on you from the third attempt (down to ×0.5); on Hard and above it *remembers* — it starts with a quarter of its best earlier experience and learns up to ×1.5 faster.
- On attack maps without waves, two minutes count as one wave.

## Settings

**Settings → RAMPANT**

The first two switches are also in the **Campaign Difficulty** window on the planet map. They are the same settings, so they apply to every planet and to custom maps.

- **Smart enemy AI** — turn the whole mod on or off.
- **Merciless mode** — the enemy knows every tactic from the first wave.
- **Intelligence cap** — *Recruits* (up to 400 experience), *Fighters* (up to 900), *Veterans* (up to 1300) or *No limit* (default). Merciless mode ignores the cap.
- **Enemy moods and cunning points** — every few waves the enemy changes its habits (lull, attack, raids, siege, onslaught). Pincers, raids and airdrops cost points; tricks that work against your defense get cheaper.
- **Recon** (off by default) — the enemy only knows the turrets it has seen.
- Difficulty outside the campaign, the effect of sector retries, and debug tools (heatmap, AI panel, experience slider).

## Install

- In game: **Mods → Import Mod → Import from GitHub** and enter `ARCYDE0078/rampant`; or
- search for `RAMPANT` in the in-game mod browser (new mods show up after the list is refreshed); or
- download `rampant.jar` from [Releases](https://github.com/ARCYDE0078/rampant/releases/latest) and put it into the game's `mods` folder.

Requires Mindustry v8, build 160 or newer. One jar for desktop and Android. In multiplayer **only the host needs the mod**.

## Good to know

- Only AI units running the base game's standard AI are taken over. Player commands, logic processors and other mods' controllers are left alone, and so are teams that use the game's **RTS AI**.
- This is an early version. It is covered by automated tests on a headless game server (160.8) and was checked in a desktop client. It has **not** yet been tested in real multiplayer or on an Android device, and the balance will likely need tuning. Bug reports and ideas are welcome in [Issues](https://github.com/ARCYDE0078/rampant/issues).

## Building

JDK 17 is required.

```
./gradlew jar          # desktop jar: build/libs/rampantDesktop.jar
./gradlew deploy       # desktop + Android, needs the Android SDK
./build-android.sh     # desktop + Android without the SDK: needs r8.jar and android21.jar in ~/.local/androiddex
```

Tests: `devtest/unit.sh` (plain Java), `devtest/engine.sh` (needs a headless server jar, path in `SERVER`), `devtest/server-smoke.sh` (checks the built jar).

## Credits

Inspired by the [Rampant](https://mods.factorio.com/mod/Rampant) mod for Factorio. Only ideas were borrowed, no code. This is an unofficial fan mod.

---

## По-русски

Мод для Mindustry, с которым вражеский ИИ становится **намного умнее** и **учится** по ходу игры. Начинает как обычный враг и открывает тактики одну за другой. Своего контента не добавляет и состав волн не меняет: меняется только то, как думают юниты ИИ.

### Тактики

При скорости обучения ×1 каждая волна даёт 100 опыта.

| Опыт | Чему учится враг |
|---:|---|
| 200 | Летающие выбирают менее прикрытые цели и облетают зенитные турели. |
| 300 | Наземные идут в обход турелей. Турели без патронов или питания угрозой не считаются. |
| 400 | Юниты копятся в отряды перед линией огня и бьют вместе. |
| 500 | Юниты с лечащей, щитовой или усиливающей аурой держатся рядом с сильными. |
| 600 | Кто-то прорвался к вашей базе - другие отряды идут в тот же пролом. |
| 700 | Враг запоминает, где недавно полегло много своих, и на время обходит эти места. |
| 800 | Отряды отступают при больших потерях или перед более сильными юнитами, по возможности к своим турелям. |
| 900 | Дальнобойные (дальность оружия от 27,5 клеток, осколки тоже помогают) расстреливают турели, не входя в их радиус. |
| 950 | Стрелки с долгим зарядом (в обычной игре это ворон), стоя рядом, придерживают огонь и бьют залпом. |
| 1000 | Умеющие взлетать перелетают стены огня, воду и стены. |
| 1200 | Носители перевозят наземных (сначала пауков) и высаживают у цели, а при сильных повреждениях раньше. |
| 1400 | Клещи: горстка дешёвых шумит на обычной дороге, а основные силы заходят с другой стороны. |
| 1500 | Под турелями со взрывами юниты расходятся пошире. |
| 1600 | Налёты на пустые турели, энергию, подвоз боеприпасов или самое загруженное производство. |
| 1700 | Приманки: крепкие ждут на краю дальности тяжёлой редкострельной турели, пока залп забирают дешёвые. |

Правила смотрят на характеристики юнитов и турелей, а не на названия, поэтому патчи карт и юниты из других модов тоже учитываются (проверены не все сочетания).

### Скорость обучения

`сложность кампании × угроза сектора × игроки × попытки`, но не выше ×3.

- **Сложность кампании:** от ×0,25 (казуальная) до ×2 (истребляющая). Вне кампании выбирается в настройках мода.
- **Угроза сектора:** от ×0,8 до ×1,3.
- **Игроки:** +25% за каждого сверх первого, не больше ×2.
- **Попытки** (по умолчанию зависят от сложности): ниже «Тяжёлой» с третьей попытки враг даёт поблажку (до ×0,5). С «Тяжёлой» он *помнит*: начинает с четвертью лучшего прежнего опыта и учится быстрее, до ×1,5.
- На картах атаки без волн две минуты считаются одной волной.

### Настройки

**Настройки → RAMPANT**

Первые два переключателя есть ещё и в окне **сложности кампании** на карте планет. Это те же самые настройки: они действуют на все планеты и на свои карты.

- **Умный ИИ врагов** - включает и выключает весь мод.
- **Беспощадный режим** - враг знает все тактики с первой волны.
- **Потолок ума** - *Новобранцы* (до 400 опыта), *Бойцы* (до 900), *Ветераны* (до 1300) или *Без предела* (по умолчанию). Беспощадный режим потолка не знает.
- **Настроения и очки хитростей** - раз в несколько волн враг меняет повадку (затишье, атака, налёты, осада, натиск). Клещи, налёты и десант стоят очков; что удаётся против вашей обороны, дешевеет.
- **Разведка** (по умолчанию выключена) - враг знает только увиденные турели.
- Сложность вне кампании, влияние попыток на секторе и отладка (тепловая карта, панель ИИ, ползунок опыта).

### Установка

- В игре: **Моды → Импортировать мод → Импортировать с GitHub**, ввести `ARCYDE0078/rampant`;
- или найти `RAMPANT` в браузере модов (новые моды появляются после обновления списка);
- или скачать `rampant.jar` из [Releases](https://github.com/ARCYDE0078/rampant/releases/latest) и положить в папку `mods`.

Нужна Mindustry v8, сборка 160 или новее. Один jar для компьютера и Android. В мультиплеере **мод нужен только хосту**.

### Важно знать

- Мод управляет только юнитами ИИ со стандартным ИИ игры. Приказы игроков, процессоры и контроллеры других модов он не трогает, как и команды с игровым **RTS ИИ**.
- Это ранняя версия. Она покрыта автотестами на сервере игры без графики (160.8) и проверена в клиенте на компьютере. В настоящем мультиплеере и на Android-устройстве мод **ещё не проверялся**, а баланс, вероятно, придётся подкручивать. Об ошибках и идеях пишите в [Issues](https://github.com/ARCYDE0078/rampant/issues).

Идея вдохновлена модом [Rampant](https://mods.factorio.com/mod/Rampant) для Factorio: взяты только идеи, без кода.
