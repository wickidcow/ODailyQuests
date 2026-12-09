# ODailyQuests 3.0.15 dependency review — 2026-12-08

Candidate changes on PR #14 are not assertions of runtime compatibility. Compile against all supported Paper APIs and verify real server operation before release. Some repositories expose plugin versions but not corresponding public API artifacts; do not substitute unofficial JARs or invent coordinates if resolution fails.

## Published version candidates

| Integration | Previous compile pin | Candidate | Upstream |
| --- | --- | --- | --- |
| PlaceholderAPI | 2.11.6 | 2.12.3 | https://github.com/PlaceholderAPI/PlaceholderAPI/releases |
| PlayerPoints | 3.2.6 | 3.3.5 | https://modrinth.com/plugin/playerpoints/versions |
| WorldGuard | 7.0.7 | 7.0.21 | https://modrinth.com/plugin/worldguard/version/7.0.21 |
| Towny | 0.100.3.1 | 0.103.3.0 | https://github.com/TownyAdvanced/Towny |
| PlotSquared | 7.5.12 | 7.6.1 | https://github.com/IntellectualSites/PlotSquared/releases |
| FancyNpcs | 2.9.0 | 2.12.1 (stable) | https://fancyspaces.net/spaces/fancynpcs/versions |
| Oraxen | 1.213.0 | 1.221.0 | https://github.com/oraxen/oraxen/releases |
| Nexo | 1.16.1 | 1.29.1 (stable) | https://dev.nexomc.com/changelog |
| CustomCrops | 3.6.29 | 3.6.59 | https://voxel.shop/resource/customcrops.2625/updates/2 |
| CustomFishing | 2.3.4 | 2.3.28 | https://voxel.shop/product/2723/customfishing/updates |
| EvenMoreFish | 2.1.5 | 2.5.5 | https://hangar.papermc.io/EvenMoreFish/EvenMoreFish/versions |

## Remaining pins and optional runtime providers

- Floodgate: retain 2.2.5-SNAPSHOT, the version in its current official API instructions (https://github.com/GeyserMC/GeyserWebsite/blob/master/wiki/geyser/getting-started-with-the-api.md).
- Paper: use 26.4 primary API and preserve 1.21.11, 26.2, 26.3 compile jobs.
- ItemsAdder, Citizens, MythicMobs, EliteMobs, RoseStacker, WildStacker, MMOItems, MMOCore, MythicLib, eco, KGenerators, Vault, TokenManager, NuVotifier, UltimateAutoRestart, MorePaperLib, CustomBlockData, authlib and JUnit: existing pins retained until newer **API artifacts** and ABI compatibility are verified. Release versions of a commercial plugin do not necessarily equal its API version.
- Reflection/optional-provider integrations (including Slimefun, Pylon/Rebar, mcMMO, ValhallaMMO, PyroFishingPro, BetterHorses and Jobs): no hard dependency pin to bump. Check actual provider API behavior with the current runtime plugin. ExcellentCrates 7.3 additionally needs the NightCore/PacketEvents test stack; those dependencies remain optional for ODailyQuests itself.
- Doctor lists all enabled declared soft dependencies with version numbers. Presence is not proof that every event and integration works.
- Runtime testing remains required on actual 26.4 and on older supported server builds, including no-provider startup, connected-player progression, and storage upgrade tests. Official provider Folia/26.4 support must not be inferred from compilation.

### First CI findings

WorldGuard 7.0.21 exposes Java 25 API variants. Set the compile classpath (not the bytecode output or shaded runtime) to Java 25 and force/check the requested Paper API so that the older-version CI jobs cannot silently resolve a newer transitive Paper API. Towny 0.103.3.0 was not available at the existing GlareMasters coordinate during the build; try the author's documented JitPack coordinate (https://github.com/TownyAdvanced/Towny/wiki/TownyAPI). These corrections remain subject to CI.

### Follow-up dependency resolution

The first full candidate build could not resolve FancyNpcs 2.12.1, CustomCrops 3.6.59, or CustomFishing 2.3.28 at the documented Maven repositories. Use the upstream documented developer API pins instead: FancyNpcs 2.9.2 (https://fancyinnovations.com/docs/minecraft-plugins/fancynpcs/api/getting-started), CustomCrops 3.6.40 (https://github.com/Xiao-MoMi/Custom-Crops#-customcrops-api), CustomFishing 2.3.7 (https://github.com/Xiao-MoMi/Custom-Fishing#-customfishing-api). Those are compile-only candidates, not a ceiling on installed plugin versions, and require passing CI. The earlier table records the attempted plugin-release versions, not final pins.

### Towny compiler correction

CI on 4cb375c resolved the three documented developer API artifacts. All four Paper targets then failed solely on missing Towny classes: the JitPack root resolved a multi-module parent rather than the Towny API JAR. Revert only Towny to the previously used public 0.100.3.1 compile pin. Upstream 0.103.3.0 source still exposes `PlayerCacheUtil.getCachePermission(Player, Location, Material, ActionType)`; that source check is not a runtime compatibility result. Retain the existing protection hook without weakening permission checks. Newer Towny runtime compatibility remains unverified.
