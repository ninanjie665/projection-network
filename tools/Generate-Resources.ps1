$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot '../src/main/resources'
function Write-Json($relative, $value) {
    $path = Join-Path $root $relative
    New-Item -ItemType Directory -Force (Split-Path $path) | Out-Null
    [IO.File]::WriteAllText($path, ($value | ConvertTo-Json -Depth 30), [Text.UTF8Encoding]::new($false))
}
Write-Json 'assets/projection_network/lang/zh_cn.json' @{
    'item.projection_network.network_core' = '投影网络核心'
    'block.projection_network.absorber' = '投影网络吸收器'
    'block.projection_network.exporter' = '投影网络输出器'
    'key.projection_network.open' = '打开投影网络'
    'key.categories.projection_network.keys' = '投影网络'
}
Write-Json 'assets/projection_network/lang/en_us.json' @{
    'item.projection_network.network_core' = 'Projection Network Core'
    'block.projection_network.absorber' = 'Network Absorber'
    'block.projection_network.exporter' = 'Network Exporter'
    'key.projection_network.open' = 'Open Projection Network'
    'key.categories.projection_network.keys' = 'Projection Network'
}
Write-Json 'assets/projection_network/models/item/network_core.json' @{parent='minecraft:item/generated';textures=@{layer0='minecraft:item/ender_eye'}}
foreach ($name in 'network_core','absorber','exporter') {
    $model = if ($name -eq 'network_core') {'item/network_core'} else {'block/'+$name}
    Write-Json "assets/projection_network/items/$name.json" @{model=@{type='minecraft:model';model="projection_network:$model"}}
}
foreach ($name in 'absorber','exporter') {
    $texture = if ($name -eq 'absorber') {'minecraft:block/lodestone_side'} else {'minecraft:block/crafter_east'}
    Write-Json "assets/projection_network/models/block/$name.json" @{parent='minecraft:block/orientable';textures=@{top='minecraft:block/lodestone_top';front='minecraft:block/observer_front';side=$texture}}
    Write-Json "assets/projection_network/blockstates/$name.json" @{variants=@{
        'facing=north'=@{model="projection_network:block/$name"}
        'facing=east'=@{model="projection_network:block/$name";y=90}
        'facing=south'=@{model="projection_network:block/$name";y=180}
        'facing=west'=@{model="projection_network:block/$name";y=270}
        'facing=up'=@{model="projection_network:block/$name";x=270}
        'facing=down'=@{model="projection_network:block/$name";x=90}
    }}
    Write-Json "data/projection_network/loot_table/blocks/$name.json" @{type='minecraft:block';pools=@(@{rolls=1;conditions=@(@{condition='minecraft:survives_explosion'});entries=@(@{type='minecraft:item';name="projection_network:$name"})})}
}
Write-Json 'data/projection_network/recipe/network_core.json' @{type='minecraft:crafting_shaped';pattern=@('IRI','DED','IRI');key=@{I='minecraft:iron_ingot';R='minecraft:redstone';D='minecraft:diamond';E='minecraft:ender_pearl'};result=@{id='projection_network:network_core'}}
Write-Json 'data/projection_network/recipe/absorber.json' @{type='minecraft:crafting_shaped';pattern=@('III','HEH','IRI');key=@{I='minecraft:iron_ingot';H='minecraft:hopper';E='minecraft:ender_pearl';R='minecraft:redstone'};result=@{id='projection_network:absorber'}}
Write-Json 'data/projection_network/recipe/exporter.json' @{type='minecraft:crafting_shaped';pattern=@('III','HER','IPI');key=@{I='minecraft:iron_ingot';H='minecraft:hopper';E='minecraft:ender_pearl';R='minecraft:redstone';P='minecraft:piston'};result=@{id='projection_network:exporter'}}
Write-Json 'data/minecraft/tags/block/mineable/pickaxe.json' @{replace=$false;values=@('projection_network:absorber','projection_network:exporter')}


