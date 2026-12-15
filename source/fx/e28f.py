import os
os.chdir('/workspace/lumi/app/src/main/java/com/mazharansari/lumi')
s=open('Mock.kt').read()
i=s.index('object Seed {'); d=0; j=i
while True:
    c=s[j]
    if c=='{': d+=1
    elif c=='}':
        d-=1
        if d==0: break
    j+=1
s=s[:i]+s[j+1:]
open('Mock.kt','w').write(s); print('seed removed')
