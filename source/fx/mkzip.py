import zipfile,os
ex=('build','.gradle','.git','node_modules','lumi-shot')
z=zipfile.ZipFile('/workspace/lumi-out/v292/Kairo-2.9.2-source.zip','w',zipfile.ZIP_DEFLATED)
for r,ds,fs in os.walk('.'):
    ds[:]=[d for d in ds if d not in ex]
    for f in fs:
        if f in('keystore.properties','local.properties') or f.endswith(('.jks','.keystore')): continue
        z.write(os.path.join(r,f))
z.close()
