<p align="center"><img src="icon.png" width="160" alt="RAMPANT icon"></p>

# RAMPANT

A Mindustry mod that makes the enemy AI **much smarter** — and lets it **learn** as the game goes on. It starts out like the usual enemy and unlocks new tactics one by one. It adds no content and does not change wave composition: only the way AI units think.

[По-русски ↓](#по-русски)

## Tactics

At ×1 learning speed every wave gives 100 experience.

**How the enemy judges danger.** For every turret it works out the damage per second the turret can deal right now: its ammo, coolant, power, heat, overdrive, shots per volley and the pauses between laser beams. A turret without ammo or power counts as zero. This builds a map of fire for each tile, and the routes the mod plots weigh how much of it they pass through. For ground units that can break walls, a wall costs only the time needed to break it, so punching through a thin wall can beat a long detour under fire.

| Experience | What the enemy learns |
|---:|---|
| 200 | Flyers pick less defended targets and fly around anti-air turrets. |
| 300 | Ground units march around turrets. Turrets without ammo or power are not counted as a threat. |
| 350 | A shock mine that one of them has stepped on is remembered together with the mines around it and walked around. Mines nobody has stepped on stay unknown. |
| 400 | Units gather into squads before a line of fire and attack together. |
| 500 | Units with healing, shield or boost auras stay close to strong allies. |
| 550 | Units standing close together break one building that is in the way, instead of each hitting its own wall, and punch through the line. |
| 600 | When someone breaks into your base, other squads join the breach. |
| 650 | When you hit buildings of an enemy base, up to two free squads nearby come to defend it. They return to their way once it goes quiet, after 30 seconds at the latest, and the base cannot call again for 45 seconds, so the whole wave can't be baited away. |
| 700 | Places where many of its units recently died become less attractive for a while. |
| 750 | Ground and naval units step out from under incoming artillery shells if they can make it in time. Under constant fire they give up and push on. |
| 800 | Squads retreat from heavy losses or stronger units, preferably under their own turrets. |
| 850 | Badly wounded ground and naval units fall back behind healers while the healthy ones move up and take the fire. |
| 900 | Long-range units (weapon range of 27.5 tiles or more, fragments help too) shell turrets while staying out of their reach. |
| 950 | Slow charged weapons (the Corvus in the base game) standing close to each other hold fire and shoot in volleys. |
| 975 | Long-range units take down force shields from a distance: together they wear down the dome, and those whose shots pierce shields go for the projector itself. |
| 1000 | Units that can boost fly over walls of fire, water and walls. They also hop off the ground just before a shot that can't hit flyers lands — a Hail or Ripple shell, a Lancer beam — so it misses them. They take off only once the shot is already on its way, and can't open fire while airborne; under constant fire they stop hopping for a while. |
| 1050 | Shield bearers lead: in a squad, units with a shield arc in front (the Tecta in the base game) walk ahead of everyone else, who slow down to let them through, and instead of sniping turrets from afar they go in first. When the shield breaks, the bearer falls back behind the rearmost squadmate, and the others don't outpace it. Once the shield is back to 40%, it returns to the front. |
| 1075 | Middle of the formation: ground units that shoot down bullets (the Cleroi in the base game) or hit the ground from 37 tiles or farther (the Anthicus) no longer walk first. While their squad has enough tougher mates nearby, they slow down until at least half of those are ahead. In turn, mates at the edge of turret fire who aren't being hit yet wait for a lagging point-defense unit, so its anti-bullet gun covers the front. Long-range ones still snipe turrets from outside their range. |
| 1100 | While your defense is short on power, half a squad is enough to strike. For a few minutes after a shortage, a gathered squad may wait up to 45 seconds for the next one. |
| 1150 | Flyers that hit the ground from 37 tiles or farther (Quell and Disrupt in the base game) stop tagging along with the strongest ally. Each takes its own firing spot on a ring just outside the reach of anything that can shoot it, away from its neighbours, and shells turrets from there; turrets that outrange it are left alone. About 30% of the tier 2–3 flyers stay next to them and take on whoever comes close, without wandering under anti-air. |
| 1200 | Carriers airlift ground units (spiders first) and drop them near the target, or earlier if badly damaged. |
| 1250 | Targeted airdrop: a carrier with a spider aboard flies behind your defenses and drops its passengers next to generators, power nodes, batteries or ammo supply. They wreck those, then head for the core. If the carrier is not expected to survive the way there, it makes a normal run. |
| 1275 | Cutting supply: ground artillery that can't reach turrets from afar (the Merui in the base game) goes for what feeds them instead: conveyors, ducts, conduits and bridges that currently have something to deliver to a turret. It picks a stretch it can shell from where fire is weakest, preferring ones closer to the turret, and moves on as soon as that line is broken. Enemy units nearby still come first, the core beats any conveyor once in range, and a squad gathering before a defense doesn't let it wander into dangerous fire alone. Coolant lines don't count. |
| 1350 | Teasing: about a tenth of the nimble units of a squad (at least one; in the base game only the Elude qualifies) drive back and forth just inside the range of a slow-firing turret whose shots they can escape, such as a Breach, Titan or Scathe, and make it waste ammo. They turn right after a shot, so a turret that leads its target misses, and swerve from a missile at the last moment. Turrets that fire too often, home in, hit instantly or have too large a blast are left alone, as are spots where other turrets would kill the teaser quickly. A badly damaged teaser goes back to the squad. |
| 1400 | Pincers: a few cheap units make noise on the usual road while the main force comes from another side. |
| 1450 | Air and ground strike together: a gathered squad gives the other half up to 30 seconds to catch up, and while turrets are busy with that half, half a squad is enough to strike. |
| 1500 | Units spread out under turrets with splash damage. |
| 1600 | Raids against empty turrets, power, ammo supply or your busiest production. Power nodes feeding your mend projectors, overdrive projectors, shields or repair blocks are targets of their own. |
| 1700 | Bait: tough units wait at the edge of a slow heavy turret while cheap ones draw its shot. |
| 1800 | A few fast flyers hunt a player's unit where turrets don't cover it, some heading it off, and break off when it gets back under them. A player who is building is hunted first and given less time before the chase starts; otherwise lone players come first. |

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
- **Enemy moods and cunning points** — every few waves the enemy changes its habits (lull, attack, raids, siege, onslaught). Pincers, raids and airlifts cost points; tricks that work against your defense get cheaper.
- **Recon** (off by default) — the enemy only knows the turrets it has seen.
- Difficulty outside the campaign, the effect of sector retries, and debug tools (heatmap, AI panel, experience slider).

## Install

- In game: **Mods → Import Mod → Import from GitHub** and enter `ARCYDE0078/rampant`; or
- search for `RAMPANT` in the in-game mod browser (new mods show up after the list is refreshed); or
- download `rampant.jar` from [Releases](https://github.com/ARCYDE0078/rampant/releases/latest) and put it into the game's `mods` folder.

Requires Mindustry v8, build 160 or newer. One jar for desktop and Android. In multiplayer **only the host needs the mod**.

## Good to know

- Only AI units running the base game's standard AI are taken over. Player commands, logic processors and other mods' controllers are left alone, and so are teams that use the game's **RTS AI**.
- This is an early version. It is covered by automated tests on a headless game server (160.8) and was checked in a desktop client, including a local two-client game (a host with the mod, a guest without it). It has **not** yet been tested over the internet or on an Android device, and the balance will likely need tuning. Bug reports and ideas are welcome in [Issues](https://github.com/ARCYDE0078/rampant/issues).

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

**Как враг оценивает опасность.** Для каждой турели считается урон в секунду, который она может выдать прямо сейчас: с учётом боеприпасов, охлаждения, питания, тепла, ускорения, числа снарядов в залпе и пауз между лучами лазера. Турель без патронов или питания - это ноль. Из этого складывается карта огня по клеткам, и маршруты мода учитывают, сколько огня придётся пройти. Для наземных, умеющих пробивать стены, стена стоит только того времени, что уйдёт на пролом, поэтому пробить тонкую стену бывает выгоднее долгого обхода под огнём.

| Опыт | Чему учится враг |
|---:|---|
| 200 | Летающие выбирают менее прикрытые цели и облетают зенитные турели. |
| 300 | Наземные идут в обход турелей. Турели без патронов или питания угрозой не считаются. |
| 350 | Шоковую мину, на которую наступили, вместе с соседними запоминают и обходят. О минах, на которых никто не подрывался, враг не знает. |
| 400 | Юниты копятся в отряды перед линией огня и бьют вместе. |
| 500 | Юниты с лечащей, щитовой или усиливающей аурой держатся рядом с сильными. |
| 550 | Стоящие рядом ломают одну мешающую постройку, а не каждый свою стену, и пробивают линию вглубь. |
| 600 | Кто-то прорвался к вашей базе - другие отряды идут в тот же пролом. |
| 650 | Когда вы бьёте по постройкам вражеской базы, до двух свободных отрядов неподалёку идут её защищать. Они возвращаются к своим делам, когда всё стихает, самое позднее через 30 секунд, а следующий вызов возможен лишь через 45 секунд - увести приманкой всю волну не выйдет. |
| 700 | Враг запоминает, где недавно полегло много своих, и на время обходит эти места. |
| 750 | Наземные и морские уходят из-под летящего снаряда артиллерии, если успевают. Под непрерывным огнём не топчутся, а идут дальше. |
| 800 | Отряды отступают при больших потерях или перед более сильными юнитами, по возможности к своим турелям. |
| 850 | Тяжелораненые наземные и морские отходят за спину лекарям, а здоровые идут вперёд и принимают огонь. |
| 900 | Дальнобойные (дальность оружия от 27,5 клеток, осколки тоже помогают) расстреливают турели, не входя в их радиус. |
| 950 | Стрелки с долгим зарядом (в обычной игре это ворон), стоя рядом, придерживают огонь и бьют залпом. |
| 975 | Дальнобойные снимают силовые щиты издалека: купол бьют общим огнём, а те, чьи снаряды проходят сквозь щит, бьют сразу по проектору. |
| 1000 | Умеющие взлетать перелетают стены огня, воду и стены. Ещё они подскакивают перед самым попаданием того, что не достаёт летящих, - снаряда града или ряби, луча копейщика, - и выстрел уходит впустую. Взлетают только на уже начатый выстрел и в воздухе не могут открыть огонь; под непрерывным обстрелом на время перестают прыгать. |
| 1050 | Щитоносцы впереди: в отряде юниты с дуговым щитом спереди (в обычной игре это Текта) идут перед всеми - остальные притормаживают и пропускают их, а расстреливать турели издалека такой юнит не встаёт, а идёт первым. Когда щит сбит, он уходит за спину самого заднего из своих, и отряд его не обгоняет. Набрав 40% щита, возвращается вперёд. |
| 1075 | Середина строя: наземные юниты, сбивающие снаряды (в обычной игре это клерой) или бьющие по земле с 37 клеток и дальше (антикус), больше не идут первыми. Пока рядом хватает своих покрепче, они притормаживают, пока хотя бы половина тех не окажется впереди. А передние у края огня турелей, пока по ним самим не бьют, ждут отставшего с противоснарядным орудием, чтобы оно прикрывало первый ряд. Дальнобойные по-прежнему расстреливают турели из-за их радиуса. |
| 1100 | Пока вашей обороне не хватает энергии, для удара достаточно половины отряда. Несколько минут после такой нехватки собравшийся отряд готов подождать следующую - до 45 секунд. |
| 1150 | Осада с воздуха: летуны, бьющие по земле с 37 клеток и дальше (в обычной игре это Подавление и Разрушение), перестают таскаться за самым сильным союзником. Каждый занимает свою огневую точку на кольце сразу за радиусом всего, что может по нему стрелять, поодаль от соседей, и расстреливает турели оттуда; турели, которые достают дальше него, он не трогает. Около 30% воздушных юнитов 2-3 уровня держатся рядом и встречают подлетевшего противника, не залезая под зенитки. |
| 1200 | Носители перевозят наземных (сначала пауков) и высаживают у цели, а при сильных повреждениях раньше. |
| 1250 | Прицельный десант: носитель с пауком на борту летит за оборону и высаживает пассажиров рядом с генераторами, энергоузлами, батареями или подвозом боеприпасов. Они ломают это и идут дальше к ядру. Если по расчёту носитель туда не долетит, он делает обычный рейс. |
| 1275 | Резка подвоза: навесная наземная артиллерия, не достающая турели издалека (в обычной игре это меруй), бьёт не по ним, а по тому, что их кормит: конвейерам, уткам, трубам и мостам, по которым турели сейчас есть что получить. Выбирает участок, по которому можно бить из самого слабого огня, охотнее ближний к турели, и переходит к следующему, как только эта линия разорвана. Враги рядом всё равно важнее, ядро в пределах выстрела важнее любого конвейера, а пока отряд копится перед обороной, в одиночку под опасный огонь за конвейером не идут. Линии охлаждения не в счёт. |
| 1350 | Дразнилки: примерно десятая часть вёртких в отряде (хотя бы один; в обычной игре это только уклонения) ездит туда-сюда на краю досягаемости редко стреляющей турели, от выстрелов которой можно уйти, - разрыва, титана, погибели - и заставляет её тратить боеприпасы впустую. Разворачиваются сразу после выстрела, и берущая упреждение турель мажет, а от ракеты уходят рывком в последний момент. Турели, которые стреляют слишком часто, наводят снаряд, бьют мгновенно или взрывом шире, чем можно проскочить, не дразнят, как и там, где другие турели быстро убили бы дразнящего. Сильно раненый возвращается к отряду. |
| 1400 | Клещи: горстка дешёвых шумит на обычной дороге, а основные силы заходят с другой стороны. |
| 1450 | Земля и воздух бьют вместе: собравшийся отряд даёт второй половине до 30 секунд, чтобы подоспеть, а пока турели заняты ею, для удара хватает половины отряда. |
| 1500 | Под турелями со взрывами юниты расходятся пошире. |
| 1600 | Налёты на пустые турели, энергию, подвоз боеприпасов или самое загруженное производство. Энергоузлы, питающие ваши ремонтные и ускоряющие проекторы, щиты и ремонтные блоки, - отдельная цель. |
| 1700 | Приманки: крепкие ждут на краю дальности тяжёлой редкострельной турели, пока залп забирают дешёвые. |
| 1800 | Несколько быстрых летунов ловят юнит игрока там, где его не прикрывают турели, часть - наперерез, и бросают погоню, когда он возвращается под них. Первыми ловят того, кто строит (и ждут с ним меньше), а среди остальных - одиночек. |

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
- **Настроения и очки хитростей** - раз в несколько волн враг меняет повадку (затишье, атака, налёты, осада, натиск). Клещи, налёты и перевозки стоят очков; что удаётся против вашей обороны, дешевеет.
- **Разведка** (по умолчанию выключена) - враг знает только увиденные турели.
- Сложность вне кампании, влияние попыток на секторе и отладка (тепловая карта, панель ИИ, ползунок опыта).

### Установка

- В игре: **Моды → Импортировать мод → Импортировать с GitHub**, ввести `ARCYDE0078/rampant`;
- или найти `RAMPANT` в браузере модов (новые моды появляются после обновления списка);
- или скачать `rampant.jar` из [Releases](https://github.com/ARCYDE0078/rampant/releases/latest) и положить в папку `mods`.

Нужна Mindustry v8, сборка 160 или новее. Один jar для компьютера и Android. В мультиплеере **мод нужен только хосту**.

### Важно знать

- Мод управляет только юнитами ИИ со стандартным ИИ игры. Приказы игроков, процессоры и контроллеры других модов он не трогает, как и команды с игровым **RTS ИИ**.
- Это ранняя версия. Она покрыта автотестами на сервере игры без графики (160.8) и проверена в клиенте на компьютере, в том числе в локальной игре из двух клиентов (хост с модом и гость без него). По интернету и на Android-устройстве мод **ещё не проверялся**, а баланс, вероятно, придётся подкручивать. Об ошибках и идеях пишите в [Issues](https://github.com/ARCYDE0078/rampant/issues).

Идея вдохновлена модом [Rampant](https://mods.factorio.com/mod/Rampant) для Factorio: взяты только идеи, без кода.
