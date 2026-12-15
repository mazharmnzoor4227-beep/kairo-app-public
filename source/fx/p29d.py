d='/workspace/lumi/app/src/main/java/com/mazharansari/lumi/'
f='Call29.kt'; s=open(d+f).read()
s=s.replace('''            val t by clock()
            Canvas(Modifier.size(size)) {''','''            val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "cr")
            val tt = inf.animateFloat(0f, 1000f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1_000_000, easing = androidx.compose.animation.core.LinearEasing)), label = "t")
            Canvas(Modifier.size(size)) { val t = tt.value''')
open(d+f,'w').write(s); print('ok')
