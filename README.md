# McSellwand

A Paper plugin featuring the **Amethyst Sellwand**, a custom Netherite Axe that sells configured items directly from supported block storage.

## Features
- Left-click or right-click storage blocks with the sellwand.
- Supports block inventories exposed through Bukkit's `InventoryHolder` API, including chests, trapped chests, barrels, hoppers, furnaces, and other compatible containers.
- Ender Chests are explicitly excluded.
- Only materials with a positive price in `config.yml` are sold. All other items remain untouched.
- Vault economy integration.
- Persistent item identification; renaming an ordinary Netherite Axe cannot make it a sellwand.
- Configurable item name, lore, enchantments, prices, and messages.
- `/sellwand give <player> [amount]` and `/sellwand reload`.

## Requirements
- Paper 1.21.4 or newer (Java 21 runtime)
- Vault
- A Vault-compatible economy provider, such as EssentialsX Economy

## Permissions
- `mcsellwand.use` — use the sellwand (default: true)
- `mcsellwand.admin` — give sellwands and reload the configuration (default: op)

## Build
Run `mvn clean package`. The plugin JAR is generated in `target/`.
