# Auto Trader

A client-side Fabric mod for Minecraft **1.21.11** and **26.2** that runs your villager trading for you. It takes items
out of your containers, walks to your villagers, trades, crafts, and puts the result away. Then it starts over.

For example: pick up sticks, sell them for emeralds, craft emerald blocks, store the blocks.

Made by **neko aka 3jjq**.

## What it does

Every round has four steps. Use all of them or only the ones you need.

1. **Pick Up**: choose the items. It fills your inventory with them, or carries the amount you type in, and fetches more when it runs low. Choose which containers it takes
   them from.
2. **Trade**: choose your villagers and switch on the trades you want. A trade can have a highest price, so it is skipped when
   demand makes it too expensive.
3. **Craft**: choose recipes from your recipe book. They are crafted in the order of your list, so one recipe can feed the next.
   **Keep** leaves some of the ingredients alone, for example emeralds for the next trade.
4. **Store**: choose as many containers as you like. When one is full it goes on to the next. What it buys and
   crafts is stored by itself, unless a trade or another recipe still needs it. You can add other items too.

Also:

- Walks with [Baritone](https://github.com/cabaletta/baritone), which is included. It never breaks or places a block.
- Containers are opened in the background, so the menu can stay open and shows live what is going on.
- Works with chests, trapped chests, barrels, shulker boxes, ender chests, hoppers, droppers and dispensers.
- Never puts anything into your hotbar, and keeps one more slot free.
- When there is nothing to do, it waits and looks again, for example until the villagers restock.
- When something does not work it says why, skips it and goes on with the rest.
- Every world, server and dimension has its own setup.
- Stops at low health. You set the number of hearts.

## Download

Get the file for your Minecraft version from the [releases](../../releases) and put it into your `mods` folder, together
with [Fabric API](https://modrinth.com/mod/fabric-api).

| Minecraft | File | [Fabric Loader](https://fabricmc.net/use/) | Java |
| --- | --- | --- | --- |
| 1.21.11 | `auto-trader-1.0.0+1.21.11.jar` | 0.17.3 or newer | 21+ |
| 26.2 | `auto-trader-1.0.0+26.2.jar` | 0.19.3 or newer | 25+ |

## How to use it

| Key | Action |
| --- | --- |
| J | Open the menu |
| Delete | Stop at once |
| Any movement key | Pause and take back control |

J and Delete can be changed under Options > Controls > Auto Trader.

1. Press **J** and open **Pick Up**. Press **Add Items** and click the items to carry. Then go to **Containers** and press
   **Select in World**: right click your containers, left click when you are done.
2. Open **Trade**, press **Select Villagers** and right click your villagers. Their trades appear in the menu. Switch on the ones
   you want.
3. Open **Craft**, press **Add Recipes** and pick what to craft. Set a crafting table with **Select Table**. Small recipes that fit
   the inventory grid do not need one.
4. Open **Store**, go to **Containers** and select where everything goes.
5. Press **Start** on the **Overview** tab.

Settings are stored in `config/auto-trader.json`.

## Good to know

- Check the rules of a server before using this there. Many forbid automation. The mod does not hide itself.
- It only clicks what it can really see from where it stands. Leave a place to stand near every villager and container.
- It opens doors and fence gates on its way and does not close them. Villagers can walk out.
- Recipes come from your recipe book. Minecraft unlocks a recipe once you have held one of its ingredients.
- Things in your hotbar are not stored, but they can be used up as payment or ingredients.
- Items are told apart by kind only. An enchanted or renamed sword counts as a sword.
- Selling a lot raises a villager's price for a while. **Max price** protects you from bad deals.
- It does not eat or fight. Use it in a safe, lit place.
- While the mod is installed, chat messages starting with `#` are Baritone commands.

## Building and testing

```
gradlew build                       # jars in versions/<version>/build/libs
gradlew :1.21.11:runClientGameTest  # plays through the mod in a hidden, silent game
gradlew :26.2:runClientGameTest
```

Building needs Java 25.

## License

[LGPL-3.0](LICENSE). Includes [Baritone](https://github.com/cabaletta/baritone) (LGPL-3.0), unmodified; see
[THIRD_PARTY.md](THIRD_PARTY.md).
