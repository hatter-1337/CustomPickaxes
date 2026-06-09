package ru.servak.custompickaxes;

import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.TileState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class CustomPickaxesPlugin extends JavaPlugin implements Listener, TabExecutor {
    private static final int EDITOR_SIZE = 27;
    private static final int BLOCK_MENU_SIZE = 54;
    private static final int BLOCKS_PER_PAGE = 45;
    private NamespacedKey pickaxeKey;
    private NamespacedKey usesKey;
    private NamespacedKey spawnerTypeKey;
    private NamespacedKey spawnerAmountKey;
    private NamespacedKey spawnerTimeKey;
    private NamespacedKey spawnerBaseCountKey;
    private NamespacedKey spawnerBaseMinKey;
    private NamespacedKey spawnerBaseMaxKey;
    private NamespacedKey spawnerProfileKey;
    private final Map<String, PickaxeType> pickaxes = new LinkedHashMap<>();
    private final Set<String> syntheticBreaks = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        pickaxeKey = new NamespacedKey(this, "custom_pickaxe_id");
        usesKey = new NamespacedKey(this, "custom_pickaxe_uses_left");
        spawnerTypeKey = new NamespacedKey(this, "spawner_type");
        spawnerAmountKey = new NamespacedKey(this, "spawner_amount_upgrades");
        spawnerTimeKey = new NamespacedKey(this, "spawner_time_upgrades");
        spawnerBaseCountKey = new NamespacedKey(this, "spawner_base_spawn_count");
        spawnerBaseMinKey = new NamespacedKey(this, "spawner_base_min_delay");
        spawnerBaseMaxKey = new NamespacedKey(this, "spawner_base_max_delay");
        spawnerProfileKey = new NamespacedKey(this, "spawner_profile");
        loadPickaxes();

        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("custompickaxe") != null) {
            getCommand("custompickaxe").setExecutor(this);
            getCommand("custompickaxe").setTabCompleter(this);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onBlockBreak(BlockBreakEvent event) {
        if (syntheticBreaks.contains(blockKey(event.getBlock()))) {
            return;
        }

        PickaxeType type = getHeldPickaxe(event.getPlayer());
        if (type == null || event.getBlock().getType() != type.targetBlock()) {
            return;
        }

        event.setDropItems(false);
        if (type.dropBlock()) {
            event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation(), createBlockDrop(event.getBlock()));
        }
        consumeUse(event.getPlayer(), type);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.LEFT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }

        Player player = event.getPlayer();
        PickaxeType type = getHeldPickaxe(player);
        Block block = event.getClickedBlock();
        if (type == null || block.getType() != type.targetBlock() || block.getType().isAir()) {
            return;
        }

        String key = blockKey(block);
        BlockBreakEvent breakEvent = new BlockBreakEvent(block, player);
        syntheticBreaks.add(key);
        try {
            getServer().getPluginManager().callEvent(breakEvent);
            if (breakEvent.isCancelled()) {
                return;
            }
        } finally {
            syntheticBreaks.remove(key);
        }

        event.setCancelled(true);
        Material brokenType = block.getType();
        ItemStack drop = createBlockDrop(block);
        block.setType(Material.AIR, false);
        if (type.dropBlock()) {
            block.getWorld().dropItemNaturally(block.getLocation(), drop == null ? new ItemStack(brokenType) : drop);
        }
        consumeUse(player, type);
    }

    @EventHandler
    public void onEditorClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof BlockMenuHolder holder) {
            handleBlockMenuClick(event, holder);
            return;
        }

        if (!(event.getInventory().getHolder() instanceof EditorHolder holder)) {
            return;
        }

        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        PickaxeType type = pickaxes.get(holder.id);
        if (type == null) {
            player.closeInventory();
            return;
        }

        int slot = event.getRawSlot();
        switch (slot) {
            case 10 -> cycleBase(player, type);
            case 12 -> openBlockMenu(player, type.id(), 0);
            case 14 -> toggleDrop(player, type);
            case 16 -> changeDurability(player, type, event.isRightClick() ? -10 : 10);
            case 22 -> player.getInventory().addItem(createPickaxe(type.id(), 1));
            default -> {
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(color("&e/custompickaxe list &7- список кирок"));
            sender.sendMessage(color("&e/custompickaxe give <id> [игрок] [кол-во] &7- выдать кирку"));
            sender.sendMessage(color("&e/custompickaxe edit <id> &7- открыть настройки"));
            sender.sendMessage(color("&e/custompickaxe create <id> &7- создать новую кирку"));
            sender.sendMessage(color("&e/custompickaxe reload &7- перезагрузить конфиг"));
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("custompickaxe.admin")) {
                sender.sendMessage(color("&cНет прав."));
                return true;
            }
            reloadConfig();
            loadPickaxes();
            sender.sendMessage(color("&aCustomPickaxes перезагружен."));
            return true;
        }

        if (args[0].equalsIgnoreCase("list")) {
            sender.sendMessage(color("&eКастомные кирки:"));
            for (PickaxeType type : pickaxes.values()) {
                sender.sendMessage(color("&7- &f" + type.id() + " &7| " + type.base() + " -> &f" + type.targetBlock() + " &7| прочность: &f" + type.maxUses()));
            }
            return true;
        }

        if (args[0].equalsIgnoreCase("create")) {
            if (!sender.hasPermission("custompickaxe.admin")) {
                sender.sendMessage(color("&cНет прав."));
                return true;
            }
            if (args.length < 2 || !args[1].matches("[a-z0-9_\\-]+")) {
                sender.sendMessage(color("&cИспользование: /custompickaxe create <id>"));
                return true;
            }
            String id = args[1].toLowerCase(Locale.ROOT);
            if (pickaxes.containsKey(id)) {
                sender.sendMessage(color("&cТакая кирка уже есть."));
                return true;
            }
            createPickaxeInConfig(id);
            reloadConfig();
            loadPickaxes();
            sender.sendMessage(color("&aСоздана кирка &f" + id + "&a. Открой /custompickaxe edit " + id));
            return true;
        }

        if (args[0].equalsIgnoreCase("edit")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Только игрок может открыть меню.");
                return true;
            }
            if (!sender.hasPermission("custompickaxe.admin")) {
                sender.sendMessage(color("&cНет прав."));
                return true;
            }
            String id = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "bedrock";
            if (!pickaxes.containsKey(id)) {
                sender.sendMessage(color("&cКирка &f" + id + " &cне найдена."));
                return true;
            }
            openEditor(player, id);
            return true;
        }

        if (!args[0].equalsIgnoreCase("give")) {
            sender.sendMessage(color("&cНеизвестная команда."));
            return true;
        }

        if (!sender.hasPermission("custompickaxe.give")) {
            sender.sendMessage(color("&cНет прав."));
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(color("&cИспользование: /custompickaxe give <id> [игрок] [кол-во]"));
            return true;
        }

        String id = args[1].toLowerCase(Locale.ROOT);
        if (!pickaxes.containsKey(id)) {
            sender.sendMessage(color("&cКирка &f" + id + " &cне найдена."));
            return true;
        }

        Player target;
        int amount = 1;
        if (args.length >= 3) {
            target = getServer().getPlayerExact(args[2]);
            if (target == null) {
                sender.sendMessage(color("&cИгрок не найден."));
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            sender.sendMessage(color("&cУкажи игрока."));
            return true;
        }
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
            } catch (NumberFormatException ignored) {
                sender.sendMessage(color("&cКоличество должно быть числом от 1 до 64."));
                return true;
            }
        }

        target.getInventory().addItem(createPickaxe(id, amount)).values()
                .forEach(item -> target.getWorld().dropItemNaturally(target.getLocation(), item));
        sender.sendMessage(color("&aКирка выдана."));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(List.of("give", "edit", "create", "list", "reload", "help"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("edit"))) {
            return filter(new ArrayList<>(pickaxes.keySet()), args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            return filter(getServer().getOnlinePlayers().stream().map(Player::getName).toList(), args[2]);
        }
        return Collections.emptyList();
    }

    private void openEditor(Player player, String id) {
        PickaxeType type = pickaxes.get(id);
        if (type == null) {
            return;
        }

        EditorHolder holder = new EditorHolder(id);
        Inventory inventory = getServer().createInventory(holder, EDITOR_SIZE, color("&8Редактор кирки: " + id));
        holder.inventory = inventory;
        inventory.setItem(4, createPickaxe(id, 1));
        inventory.setItem(10, namedItem(type.base().material(), "&eТип кирки", List.of("&7Сейчас: &f" + type.base().displayName(), "&7Клик: следующий тип.")));
        inventory.setItem(12, namedItem(type.targetBlock(), "&cБлок для ломания", List.of("&7Сейчас: &f" + type.targetBlock().name(), "&aЛКМ: следующий", "&cПКМ: предыдущий")));
        inventory.setItem(14, namedItem(type.dropBlock() ? Material.CHEST : Material.BARRIER, "&aДроп блока", List.of("&7Сейчас: " + (type.dropBlock() ? "&aвключен" : "&cвыключен"), "&7Клик: переключить.")));
        inventory.setItem(16, namedItem(Material.ANVIL, "&bКастомная прочность", List.of("&7Сейчас: &f" + type.maxUses() + " использ.", "&aЛКМ: +10", "&cПКМ: -10")));
        inventory.setItem(22, namedItem(Material.EMERALD_BLOCK, "&dВыдать тестовую кирку", List.of("&7Клик: получить 1 штуку.")));
        player.openInventory(inventory);
    }

    private void handleBlockMenuClick(org.bukkit.event.inventory.InventoryClickEvent event, BlockMenuHolder holder) {
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= BLOCK_MENU_SIZE) {
            return;
        }
        if (rawSlot == 45) {
            openBlockMenu(player, holder.id, Math.max(0, holder.page - 1));
            return;
        }
        if (rawSlot == 49) {
            openEditor(player, holder.id);
            return;
        }
        if (rawSlot == 53) {
            openBlockMenu(player, holder.id, holder.page + 1);
            return;
        }
        if (rawSlot >= BLOCKS_PER_PAGE) {
            return;
        }

        List<Material> blocks = selectableBlocks();
        int index = holder.page * BLOCKS_PER_PAGE + rawSlot;
        if (index >= blocks.size()) {
            return;
        }

        Material selected = blocks.get(index);
        getConfig().set("pickaxes." + holder.id + ".target-block", selected.name());
        saveConfig();
        reloadConfig();
        loadPickaxes();
        player.sendMessage(color("&aБлок для ломания: &f" + selected.name()));
        openEditor(player, holder.id);
    }

    private void openBlockMenu(Player player, String id, int requestedPage) {
        PickaxeType type = pickaxes.get(id);
        if (type == null) {
            return;
        }

        List<Material> blocks = selectableBlocks();
        int maxPage = Math.max(0, (blocks.size() - 1) / BLOCKS_PER_PAGE);
        int page = Math.max(0, Math.min(requestedPage, maxPage));
        BlockMenuHolder holder = new BlockMenuHolder(id, page);
        Inventory inventory = getServer().createInventory(holder, BLOCK_MENU_SIZE, color("&8Блок кирки " + (page + 1) + "/" + (maxPage + 1)));
        holder.inventory = inventory;

        int start = page * BLOCKS_PER_PAGE;
        for (int slot = 0; slot < BLOCKS_PER_PAGE; slot++) {
            int index = start + slot;
            if (index >= blocks.size()) {
                break;
            }
            Material material = blocks.get(index);
            boolean selected = material == type.targetBlock();
            inventory.setItem(slot, namedItem(material, (selected ? "&a" : "&f") + material.name(), List.of(
                    selected ? "&aВыбрано сейчас" : "&7Клик: выбрать этот блок."
            )));
        }

        inventory.setItem(45, namedItem(Material.ARROW, "&eПредыдущая страница", List.of("&7Нажми, чтобы вернуться назад.")));
        inventory.setItem(49, namedItem(Material.BARRIER, "&cНазад", List.of("&7Вернуться в редактор кирки.")));
        inventory.setItem(53, namedItem(Material.ARROW, "&eСледующая страница", List.of("&7Нажми, чтобы продолжить.")));
        player.openInventory(inventory);
    }

    private ItemStack createPickaxe(String id, int amount) {
        PickaxeType type = pickaxes.get(id);
        if (type == null) {
            type = fallbackPickaxe(id);
        }
        ItemStack item = new ItemStack(type.base().material(), amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(type.name()));
            List<String> lore = new ArrayList<>();
            for (String line : type.lore()) {
                lore.add(color(line));
            }
            lore.add(color("&7Ломает: &f" + type.targetBlock().name()));
            lore.add(color("&7Осталось использований: &f" + type.maxUses()));
            meta.setLore(lore);
            meta.setUnbreakable(true);
            meta.getPersistentDataContainer().set(pickaxeKey, PersistentDataType.STRING, type.id());
            meta.getPersistentDataContainer().set(usesKey, PersistentDataType.INTEGER, type.maxUses());
            if (type.customModelData() > 0) {
                meta.setCustomModelData(type.customModelData());
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private PickaxeType getHeldPickaxe(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        String id = meta == null ? null : meta.getPersistentDataContainer().get(pickaxeKey, PersistentDataType.STRING);
        return id == null ? null : pickaxes.get(id);
    }

    private void consumeUse(Player player, PickaxeType type) {
        if (player.getGameMode() == GameMode.CREATIVE) {
            return;
        }

        ItemStack item = player.getInventory().getItemInMainHand();
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }

        int usesLeft = meta.getPersistentDataContainer().getOrDefault(usesKey, PersistentDataType.INTEGER, type.maxUses()) - 1;
        if (usesLeft <= 0) {
            player.getInventory().setItemInMainHand(null);
            player.sendMessage(color("&cКастомная кирка сломалась."));
            return;
        }

        meta.getPersistentDataContainer().set(usesKey, PersistentDataType.INTEGER, usesLeft);
        List<String> lore = new ArrayList<>();
        for (String line : type.lore()) {
            lore.add(color(line));
        }
        lore.add(color("&7Ломает: &f" + type.targetBlock().name()));
        lore.add(color("&7Осталось использований: &f" + usesLeft));
        meta.setLore(lore);
        if (meta instanceof Damageable damageable) {
            damageable.setDamage(0);
        }
        item.setItemMeta(meta);
    }

    private void loadPickaxes() {
        pickaxes.clear();
        ConfigurationSection section = getConfig().getConfigurationSection("pickaxes");
        if (section == null) {
            pickaxes.put("bedrock", fallbackPickaxe("bedrock"));
            return;
        }
        for (String id : section.getKeys(false)) {
            String path = "pickaxes." + id + ".";
            PickaxeBase base = PickaxeBase.fromConfig(getConfig().getString(path + "base", "DIAMOND"));
            Material target = Material.matchMaterial(getConfig().getString(path + "target-block", "BEDROCK"));
            if (target == null || !target.isBlock()) {
                target = Material.BEDROCK;
            }
            String normalized = id.toLowerCase(Locale.ROOT);
            pickaxes.put(normalized, new PickaxeType(
                    normalized,
                    getConfig().getString(path + "name", "&dКастомная кирка"),
                    getConfig().getStringList(path + "lore"),
                    base,
                    target,
                    getConfig().getBoolean(path + "drop-block", true),
                    Math.max(1, getConfig().getInt(path + "max-uses", 100)),
                    getConfig().getInt(path + "custom-model-data", 0)
            ));
        }
    }

    private void createPickaxeInConfig(String id) {
        String path = "pickaxes." + id + ".";
        getConfig().set(path + "name", "&dКастомная кирка " + id);
        getConfig().set(path + "lore", List.of("&7Настраивается через /custompickaxe edit " + id));
        getConfig().set(path + "base", "DIAMOND");
        getConfig().set(path + "target-block", "BEDROCK");
        getConfig().set(path + "drop-block", true);
        getConfig().set(path + "max-uses", 100);
        getConfig().set(path + "custom-model-data", 0);
        saveConfig();
    }

    private void cycleBase(Player player, PickaxeType type) {
        PickaxeBase[] values = PickaxeBase.values();
        int next = (type.base().ordinal() + 1) % values.length;
        getConfig().set("pickaxes." + type.id() + ".base", values[next].name());
        saveReloadOpen(player, type.id(), "&aТип кирки изменен.");
    }

    private void cycleTargetBlock(Player player, PickaxeType type, int direction) {
        List<Material> blocks = selectableBlocks();
        int index = Math.max(0, blocks.indexOf(type.targetBlock()));
        int next = Math.floorMod(index + direction, blocks.size());
        getConfig().set("pickaxes." + type.id() + ".target-block", blocks.get(next).name());
        saveReloadOpen(player, type.id(), "&aБлок изменен на &f" + blocks.get(next).name());
    }

    private void toggleDrop(Player player, PickaxeType type) {
        getConfig().set("pickaxes." + type.id() + ".drop-block", !type.dropBlock());
        saveReloadOpen(player, type.id(), "&aНастройка дропа переключена.");
    }

    private List<Material> selectableBlocks() {
        return List.of(Material.values()).stream()
                .filter(material -> material.isBlock() && material.isItem() && material != Material.AIR
                        && material != Material.CAVE_AIR && material != Material.VOID_AIR)
                .sorted((first, second) -> first.name().compareTo(second.name()))
                .toList();
    }

    private void changeDurability(Player player, PickaxeType type, int delta) {
        int value = Math.max(1, type.maxUses() + delta);
        getConfig().set("pickaxes." + type.id() + ".max-uses", value);
        saveReloadOpen(player, type.id(), "&aПрочность: &f" + value);
    }

    private void saveReloadOpen(Player player, String id, String message) {
        saveConfig();
        reloadConfig();
        loadPickaxes();
        player.sendMessage(color(message));
        openEditor(player, id);
    }

    private ItemStack namedItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(color(name));
            meta.setLore(lore.stream().map(this::color).toList());
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createBlockDrop(Block block) {
        ItemStack item = new ItemStack(block.getType());
        ItemMeta meta = item.getItemMeta();
        BlockState state = block.getState();
        if (meta instanceof BlockStateMeta blockStateMeta) {
            try {
                blockStateMeta.setBlockState(state);
                saveSpawnerData(blockStateMeta, state);
                item.setItemMeta(blockStateMeta);
            } catch (IllegalArgumentException ignored) {
                item.setItemMeta(meta);
            }
        } else if (meta != null) {
            item.setItemMeta(meta);
        }
        return item;
    }

    private void saveSpawnerData(BlockStateMeta meta, BlockState state) {
        if (!(state instanceof CreatureSpawner spawner)) {
            return;
        }
        if (spawner.getSpawnedType() != null) {
            meta.getPersistentDataContainer().set(spawnerTypeKey, PersistentDataType.STRING, spawner.getSpawnedType().name());
        }
        if (spawner instanceof TileState tileState) {
            copyInt(tileState, meta, new NamespacedKey("customspawners", "amount_upgrades"), spawnerAmountKey);
            copyInt(tileState, meta, new NamespacedKey("customspawners", "time_upgrades"), spawnerTimeKey);
            copyInt(tileState, meta, new NamespacedKey("customspawners", "base_spawn_count"), spawnerBaseCountKey);
            copyInt(tileState, meta, new NamespacedKey("customspawners", "base_min_delay"), spawnerBaseMinKey);
            copyInt(tileState, meta, new NamespacedKey("customspawners", "base_max_delay"), spawnerBaseMaxKey);
            String profile = tileState.getPersistentDataContainer().get(new NamespacedKey("customspawneggs", "custom_spawner_profile"), PersistentDataType.STRING);
            if (profile != null) {
                meta.getPersistentDataContainer().set(spawnerProfileKey, PersistentDataType.STRING, profile);
            }
        }
        if (meta.getBlockState() instanceof CreatureSpawner itemSpawner) {
            if (spawner.getSpawnedType() != null) {
                itemSpawner.setSpawnedType(spawner.getSpawnedType());
            }
            if (spawner instanceof TileState source && itemSpawner instanceof TileState target) {
                copyInt(source, target, new NamespacedKey("customspawners", "amount_upgrades"));
                copyInt(source, target, new NamespacedKey("customspawners", "time_upgrades"));
                copyInt(source, target, new NamespacedKey("customspawners", "base_spawn_count"));
                copyInt(source, target, new NamespacedKey("customspawners", "base_min_delay"));
                copyInt(source, target, new NamespacedKey("customspawners", "base_max_delay"));
                String profile = source.getPersistentDataContainer().get(new NamespacedKey("customspawneggs", "custom_spawner_profile"), PersistentDataType.STRING);
                if (profile != null) {
                    target.getPersistentDataContainer().set(new NamespacedKey("customspawneggs", "custom_spawner_profile"), PersistentDataType.STRING, profile);
                }
            }
            meta.setBlockState(itemSpawner);
        }
    }

    private void copyInt(TileState source, ItemMeta target, NamespacedKey from, NamespacedKey to) {
        Integer value = source.getPersistentDataContainer().get(from, PersistentDataType.INTEGER);
        if (value != null) {
            target.getPersistentDataContainer().set(to, PersistentDataType.INTEGER, value);
        }
    }

    private void copyInt(TileState source, TileState target, NamespacedKey key) {
        Integer value = source.getPersistentDataContainer().get(key, PersistentDataType.INTEGER);
        if (value != null) {
            target.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, value);
        }
    }

    private PickaxeType fallbackPickaxe(String id) {
        return new PickaxeType(id, "&dКирка бедрока", List.of("&7Ломает бедрок."), PickaxeBase.DIAMOND, Material.BEDROCK, true, 100, 0);
    }

    private String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text == null ? "" : text);
    }

    private String blockKey(Block block) {
        return block.getWorld().getName() + "," + block.getX() + "," + block.getY() + "," + block.getZ();
    }

    private List<String> filter(List<String> values, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }

    private enum PickaxeBase {
        WOODEN(Material.WOODEN_PICKAXE, "Деревянная кирка"),
        STONE(Material.STONE_PICKAXE, "Каменная кирка"),
        IRON(Material.IRON_PICKAXE, "Железная кирка"),
        GOLDEN(Material.GOLDEN_PICKAXE, "Золотая кирка"),
        DIAMOND(Material.DIAMOND_PICKAXE, "Алмазная кирка"),
        NETHERITE(Material.NETHERITE_PICKAXE, "Незеритовая кирка");

        private final Material material;
        private final String displayName;

        PickaxeBase(Material material, String displayName) {
            this.material = material;
            this.displayName = displayName;
        }

        Material material() {
            return material;
        }

        String displayName() {
            return displayName;
        }

        static PickaxeBase fromConfig(String raw) {
            if (raw == null) {
                return DIAMOND;
            }
            try {
                return PickaxeBase.valueOf(raw.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return DIAMOND;
            }
        }
    }

    private static final class EditorHolder implements InventoryHolder {
        private final String id;
        private Inventory inventory;

        private EditorHolder(String id) {
            this.id = id;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final class BlockMenuHolder implements InventoryHolder {
        private final String id;
        private final int page;
        private Inventory inventory;

        private BlockMenuHolder(String id, int page) {
            this.id = id;
            this.page = page;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private record PickaxeType(
            String id,
            String name,
            List<String> lore,
            PickaxeBase base,
            Material targetBlock,
            boolean dropBlock,
            int maxUses,
            int customModelData
    ) {
    }
}
