d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
f='Call29.kt'; s=open(d+f).read()
s=s.replace('import androidx.compose.foundation.Canvas\n','import androidx.compose.foundation.Canvas\nimport androidx.compose.animation.core.animateFloat\n',1)
open(d+f,'w').write(s); print('ok')
