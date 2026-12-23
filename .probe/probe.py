import json, re, subprocess, urllib.request, os, sys
def get(u): return urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent":"probe"})).read()
man=json.loads(get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))
m=json.loads(get(next(x["url"] for x in man["versions"] if x["id"]=="26.4.1")))
open("/tmp/26.4.1.jar","wb").write(get(m["downloads"]["client"]["url"]))
open("/tmp/vf.jar","wb").write(get("https://repo1.maven.org/maven2/org/vineflower/vineflower/1.11.1/vineflower-1.11.1.jar"))
E="net/minecraft/world/entity/"
want={E+"LivingEntity":["canFreeze","isFullyFrozen","freez","Frozen","isInvulnerableTo"],E+"Entity":["canFreeze","freez","Frozen","isInvulnerableToBase"],E+"Mob":["convertTo"],E+"ConversionType":["convert"],E+"monster/skeleton/Skeleton":["reez","tick"],E+"monster/zombie/Zombie":["reez","convert","finalizeSpawn","tick"],E+"boss/enderdragon/EnderDragon":["aiStep","canFreeze"],E+"boss/wither/WitherBoss":["canFreeze","aiStep"],"net/minecraft/world/entity/projectile/throwableitemprojectile/IceBall":["onHit"]}
os.makedirs("/tmp/c",exist_ok=True)
subprocess.run(["unzip","-qo","/tmp/26.4.1.jar"]+[w+"*.class" for w in want]+["net/minecraft/client/gui/GuiPipeline*","-d","/tmp/c"])
subprocess.run("java -jar /tmp/vf.jar -dgs=1 -log=ERROR -e=/tmp/26.4.1.jar /tmp/c /tmp/s >/dev/null 2>&1",shell=True)
for w,keys in want.items():
    p=f"/tmp/s/{w}.java"
    print("\n####",w)
    if not os.path.exists(p): print("missing"); continue
    L=open(p).read().split("\n"); i=0
    ind=3
    while i<len(L):
        mm=re.match(r"^   [a-zA-Z@].*\(.*\{\s*$",L[i])
        if mm:
            j=i
            while j<len(L) and L[j]!="   }": j+=1
            body="\n".join(L[i:j+1])
            name=re.search(r"(\w+)\(",L[i]).group(1)
            if any(k in name for k in keys) or ("reez" in body and "ENTITY" not in name and len(body)<9000): print(body)
            i=j
        i+=1
print(open("/tmp/s/net/minecraft/client/gui/GuiPipeline.java").read()[:1500])
