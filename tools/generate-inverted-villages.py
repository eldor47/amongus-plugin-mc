"""Generate cavern roads connected to actual vanilla village buildings.
No external libraries or vanilla structure files are copied. Run with Python 3.
"""
from pathlib import Path
import gzip, json, struct

ROOT = Path(__file__).resolve().parents[1] / 'src/main/resources/datapack/data/inverted'
DATA_VERSION = 5023  # Minecraft 26.3

class Byte(int): pass
class Double(float): pass

def kind(value):
    if isinstance(value, Byte): return 1
    if isinstance(value, int): return 3
    if isinstance(value, Double): return 6
    if isinstance(value, str): return 8
    if isinstance(value, list): return 9
    if isinstance(value, dict): return 10
    raise TypeError(value)

def string(s):
    b = s.encode('utf-8')
    return struct.pack('>H', len(b)) + b

def payload(value):
    k = kind(value)
    if k == 1: return struct.pack('>b', value)
    if k == 3: return struct.pack('>i', value)
    if k == 6: return struct.pack('>d', value)
    if k == 8: return string(value)
    if k == 9:
        t = kind(value[0]) if value else 0
        assert all(kind(x) == t for x in value)
        return bytes([t]) + struct.pack('>i', len(value)) + b''.join(payload(x) for x in value)
    if k == 10:
        return b''.join(bytes([kind(v)]) + string(key) + payload(v) for key,v in value.items()) + b'\x00'
    raise TypeError(value)

def make_village(style, small_count, jobs, farms):
    # The only authored structure is an excavated road/meeting area. All buildings
    # are selected from Minecraft's installed vanilla village templates. Rigid
    # placement keeps them below the Nether roof (terrain_matching would climb it).
    width, length = 7, 49
    palette, palette_keys, blocks, entities = [], {}, {}, []
    def put(x,y,z,name,props=None,nbt=None):
        state = {'id':'minecraft:'+name}
        if props: state['properties'] = props
        key=json.dumps(state,sort_keys=True)
        if key not in palette_keys:
            palette_keys[key]=len(palette);palette.append(state)
        out={'pos':[x,y,z],'state':palette_keys[key]}
        if nbt is not None:out['nbt']=nbt
        blocks[(x,y,z)]=out
    for x in range(width):
        for z in range(length):
            put(x,0,z,'stone')
            put(x,1,z,'dirt_path' if 1<=x<=5 else 'grass_block')
            for y in range(2,11): put(x,y,z,'air')
    def connector(x,z,facing,pool):
        put(x,2,z,'jigsaw',{'orientation':facing+'_up'},{
            'id':'minecraft:jigsaw','name':'inverted:road',
            'target':'minecraft:building_entrance',
            'pool':f'inverted:cavern_village/{style}_{pool}',
            'final_state':'minecraft:air','joint':'aligned',
            'selection_priority':0,'placement_priority':0})
    for z in (8,24,40):
        connector(0,z,'west','homes' if z!=24 else 'jobs')
        connector(width-1,z,'east','homes' if z!=24 else 'jobs')
    connector(3,length-1,'south','farms')
    for x,z in ((1,15),(5,15),(1,33),(5,33)):
        put(x,2,z,'cobblestone_wall')
        put(x,3,z,'torch')
    put(3,2,24,'stone_bricks')
    put(3,3,24,'bell',{'attachment':'floor','facing':'north','powered':'false'})
    for x,z in ((2,8),(4,14),(2,34),(4,40)):
        entities.append({'pos':[Double(x+0.5),Double(2.0),Double(z+0.5)],
                         'blockPos':[x,2,z],'nbt':{'id':'minecraft:villager','PersistenceRequired':Byte(1)}})
    data={'DataVersion':DATA_VERSION,'size':[width,11,length],'palette':palette,'blocks':list(blocks.values()),'entities':entities}
    target=ROOT/'structure'/'cavern_village'/f'{style}.nbt'
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_bytes(gzip.compress(b'\x0a\x00\x00'+payload(data),mtime=0))
    def write_pool(name, entries):
        pool={'fallback':'minecraft:empty','elements':[{'weight':1,'element':{
            'element_type':'minecraft:single_pool_element','location':loc,
            'processors':processors,'projection':'rigid'}} for loc,processors in entries]}
        path=ROOT/'worldgen/template_pool/cavern_village'/f'{name}.json'
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text(json.dumps(pool,indent=2)+'\n')
    write_pool(style,[(f'inverted:cavern_village/{style}',{'processors':[]})])
    def refs(names, processor):
        return [(f'minecraft:village/{style}/houses/{style}_{name}',processor) for name in names]
    moss='minecraft:mossify_10_percent' if style in ('plains','taiga') else {'processors':[]}
    write_pool(style+'_homes',refs([f'small_house_{i}' for i in range(1,small_count+1)],moss))
    write_pool(style+'_jobs',refs(jobs,moss))
    write_pool(style+'_farms',refs(farms,'minecraft:farm_'+style))

for spec in [
    ('plains',8,['butcher_shop_1','tool_smith_1','fletcher_house_1','armorer_house_1','library_1','weaponsmith_1'],['large_farm_1','small_farm_1']),
    ('desert',8,['butcher_shop_1','tool_smith_1','fletcher_house_1','armorer_1','library_1','weaponsmith_1'],['large_farm_1','farm_1','farm_2']),
    ('savanna',8,['butchers_shop_1','tool_smith_1','fletcher_house_1','armorer_1','library_1','weaponsmith_1'],['large_farm_1','large_farm_2','small_farm']),
    ('snowy',8,['butchers_shop_1','tool_smith_1','fletcher_house_1','armorer_house_1','library_1','weapon_smith_1'],['farm_1','farm_2']),
    ('taiga',5,['butcher_shop_1','tool_smith_1','fletcher_house_1','armorer_house_1','library_1','weaponsmith_1'],['large_farm_1','large_farm_2'])
]:
    make_village(*spec)
