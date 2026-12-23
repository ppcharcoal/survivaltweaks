import json, re, subprocess, sys, zipfile, urllib.request, difflib, os
def get(u): return urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent":"probe"})).read()
man=json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
print("LATEST", man["latest"])
for v in ("26.3","26.4","26.4.1"):
    m=json.loads(get(next(x["url"] for x in man["versions"] if x["id"]==v)))
    open(f"/tmp/{v}.jar","wb").write(get(m["downloads"]["client"]["url"]))
for n,u in (("api","https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml"),("loader","https://maven.fabricmc.net/net/fabricmc/fabric-loader/maven-metadata.xml"),("loom","https://maven.fabricmc.net/net/fabricmc/fabric-loom/maven-metadata.xml")):
    print("VERS",n,re.findall(r"<version>([^<]+)",get(u).decode())[-9:])
print("GRADLE",json.loads(get("https://services.gradle.org/versions/current"))["version"])
A=zipfile.ZipFile("/tmp/26.3.jar"); B=zipfile.ZipFile("/tmp/26.4.1.jar"); C=zipfile.ZipFile("/tmp/26.4.jar")
a=set(A.namelist()); b=set(B.namelist())
D="data/minecraft/"
def sect(t): print("\n#### "+t)
sect("ice caves biome"); print(json.dumps(json.loads(B.read(D+"worldgen/biome/ice_caves.json")))[:2500])
for n in sorted(b):
    if n.startswith(D+"worldgen/biome/") and b"frostbite" in B.read(n): print(n.split("/")[-1])
print(B.read(D+"loot_table/entities/frostbite.json").decode()[:1500])
def jp(j,c): 
    r=subprocess.run(["javap","-p","-c","-cp",f"/tmp/{j}.jar",c],capture_output=True,text=True).stdout
    return re.sub(r"#\d+(,\s+\d+)?\s*","",re.sub(r"(?m)^\s+\d+: ","  ",r))
sect("entity types")
e=lambda j:set(re.findall(r"EntityType<[^;]*> (\w+);",jp(j,"net.minecraft.world.entity.EntityTypes")))
print(e("26.4.1")-e("26.3"), e("26.3")-e("26.4.1"))
P="net.minecraft.world."
def meth(j,c,name):
    return [m for m in jp(j,c).split("\n\n") if re.search(r"[ .]"+name+r"\(",m.strip().split("\n")[0]) or re.search(r"^\s+[^\n]*\b"+name+r"\([^\n]*;\n\s+Code",m)]
sect("method diffs")
for c,ms in ((P+"entity.LivingEntity",["addEffect","canBeAffected","forceAddEffect","dropAllDeathLoot","die","checkTotemDeathProtection","canFreeze"]),(P+"entity.player.Player",["dropEquipment","isSleepingLongEnough","canFreeze"]),(P+"entity.boss.enderdragon.EnderDragon",["addEffect","hurt","reallyHurt","canBeAffected"]),(P+"entity.boss.wither.WitherBoss",["addEffect","canBeAffected"]),(P+"inventory.AnvilMenu",["createResult","mayPickup"]),(P+"entity.projectile.arrow.Arrow",["doPostHurtEffects"]),(P+"entity.Mob",["convertTo"]),("net.minecraft.client.gui.Hud",["extractFood","extractArmor","extractPlayerHealth"]),("net.minecraft.client.gui.Gui",["extractFood","extractArmor"]),(P+"food.FoodData",["tick","eat","needsFood"])):
    for m in ms:
        x="\n".join(meth("26.3",c,m)); y="\n".join(meth("26.4.1",c,m))
        print("==",c.split(".")[-1],m,"SAME" if x==y else "CHANGED",len(x),len(y))
        if x!=y: print("\n".join([l[:190] for l in difflib.unified_diff(x.splitlines(),y.splitlines(),lineterm="",n=2)][:70]))
sect("canBeAffected 26.4.1"); print("\n".join(meth("26.4.1",P+"entity.LivingEntity","canBeAffected")))
sect("freezing classes")
fr=[n for n in b if n.startswith("net/minecraft") and re.search(r"Frostbite|Freezing|FreezeMob",n) and "client" not in n]; print(fr)
for n in fr:
    if "$" not in n: print(subprocess.run(["javap","-p","-c","-cp","/tmp/26.4.1.jar",n[:-6].replace("/",".")],capture_output=True,text=True).stdout[:9000])
sect("freeze users")
for n in sorted(b):
    if n.startswith("net/minecraft/world") and n.endswith(".class"):
        z=B.read(n)
        if b"canFreeze" in z or b"IMMUNE_TO_FREEZING" in z or b"FREEZING" in z: print(n)
