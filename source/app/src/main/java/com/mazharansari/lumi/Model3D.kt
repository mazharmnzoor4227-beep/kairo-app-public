package com.mazharansari.lumi

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

fun is3d26(name: String) = name.substringAfterLast('.').lowercase() in listOf("glb", "gltf")

/** Rotatable 3D preview card for a .glb model: drag to rotate, pinch to zoom, auto-rotates until touched. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Model3DCard26(f: File) {
    if (!f.isFile) return
    val p = pal; val ctx = LocalContext.current
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.card)
        .border(0.8.dp, p.line, RoundedCornerShape(20.dp))) {
        Box(Modifier.fillMaxWidth().height(300.dp).background(Color(0xFF101014))) {
            key(f.path, f.lastModified()) {
                AndroidView({ c ->
                    WebView(c).apply {
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        settings.javaScriptEnabled = true
                        settings.allowFileAccess = true
                        @Suppress("DEPRECATION") settings.allowFileAccessFromFileURLs = true
                        settings.builtInZoomControls = false; settings.displayZoomControls = false
                        loadDataWithBaseURL("file://" + (f.parentFile?.absolutePath ?: "") + "/",
                            MODEL3D_HTML.replace("__FILE__", f.name), "text/html", "utf-8", null)
                    }
                }, Modifier.fillMaxSize())
            }
            Row(Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Globe, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text(" 3D · drag to rotate", color = Color.White, fontSize = 12.sp)
            }
        }
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Coral.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center) {
                    Text("3D", color = Coral, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(f.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("3D model · " + size26(f.length()) + " · pinch to zoom", color = p.muted, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            ShareSaveRow26(f)
        }
    }
}

/** Self-contained GLB viewer (no CDN, works offline): parses glTF binary, WebGL lambert shading. */
private val MODEL3D_HTML = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>html,body{margin:0;height:100%;background:#101014;overflow:hidden}canvas{width:100%;height:100%;display:block;touch-action:none}
#msg{position:absolute;inset:0;display:grid;place-items:center;color:#aaa;font:14px system-ui}</style>
<canvas id="c"></canvas><div id="msg">Loading 3D model…</div>
<script>
var FILE="__FILE__";
function parseGLB(buf){
  var dv=new DataView(buf);
  if(dv.getUint32(0,true)!==0x46546C67) throw new Error("not glb");
  var off=12,json=null,bin=null;
  while(off<buf.byteLength){var len=dv.getUint32(off,true),type=dv.getUint32(off+4,true);
    var chunk=buf.slice(off+8,off+8+len);
    if(type===0x4E4F534A) json=JSON.parse(new TextDecoder().decode(chunk));
    else if(type===0x004E4942) bin=chunk;
    off+=8+len;}
  return {json:json,bin:bin};
}
function accessor(g,i){
  var a=g.json.accessors[i],bv=g.json.bufferViews[a.bufferView];
  var comp={5120:Int8Array,5121:Uint8Array,5122:Int16Array,5123:Uint16Array,5125:Uint32Array,5126:Float32Array}[a.componentType];
  var ncomp={SCALAR:1,VEC2:2,VEC3:3,VEC4:4}[a.type];
  var stride=bv.byteStride||comp.BYTES_PER_ELEMENT*ncomp;
  var start=(bv.byteOffset||0)+(a.byteOffset||0);
  var out=new Float32Array(a.count*ncomp),src=new comp(g.bin);
  var elemBytes=comp.BYTES_PER_ELEMENT;
  for(var j=0;j<a.count;j++)for(var k=0;k<ncomp;k++)
    out[j*ncomp+k]=src[(start+j*stride)/elemBytes+k];
  return out;
}
function indices(g,i){
  var a=g.json.accessors[i],bv=g.json.bufferViews[a.bufferView];
  var comp={5121:Uint8Array,5123:Uint16Array,5125:Uint32Array}[a.componentType];
  var start=(bv.byteOffset||0)+(a.byteOffset||0);
  return new Uint32Array(new comp(g.bin,start,a.count));
}
function matMul(a,b){var o=new Float32Array(16);
  for(var c=0;c<4;c++)for(var r=0;r<4;r++){var s=0;for(var k=0;k<4;k++)s+=a[k*4+r]*b[c*4+k];o[c*4+r]=s;}return o;}
function nodeMat(n){
  if(n.matrix) return new Float32Array(n.matrix);
  var t=n.translation||[0,0,0],q=n.rotation||[0,0,0,1],s=n.scale||[1,1,1];
  var x=q[0],y=q[1],z=q[2],w=q[3];
  var m=new Float32Array([1-2*(y*y+z*z),2*(x*y+z*w),2*(x*z-y*w),0, 2*(x*y-z*w),1-2*(x*x+z*z),2*(y*z+x*w),0,
    2*(x*z+y*w),2*(y*z-x*w),1-2*(x*x+y*y),0, t[0],t[1],t[2],1]);
  var sm=new Float32Array([s[0],0,0,0, 0,s[1],0,0, 0,0,s[2],0, 0,0,0,1]);
  return matMul(m,sm);
}
fetch(FILE).then(function(r){return r.arrayBuffer();}).then(function(buf){
  var g=parseGLB(buf),meshes=[];
  var scene=g.json.scenes[g.json.scene||0];
  function walk(ni,parent){
    var n=g.json.nodes[ni],m=matMul(parent,nodeMat(n));
    if(n.mesh!==undefined){
      g.json.meshes[n.mesh].primitives.forEach(function(pr){
        var pos=accessor(g,pr.attributes.POSITION);
        var nor=pr.attributes.NORMAL!==undefined?accessor(g,pr.attributes.NORMAL):null;
        var idx=pr.indices!==undefined?indices(g,pr.indices):null;
        var col=[0.8,0.8,0.85,1];
        if(pr.material!==undefined){var mt=g.json.materials[pr.material];
          if(mt.pbrMetallicRoughness&&mt.pbrMetallicRoughness.baseColorFactor)col=mt.pbrMetallicRoughness.baseColorFactor;}
        meshes.push({pos:pos,nor:nor,idx:idx,col:col,mat:m});
      });
    }
    (n.children||[]).forEach(function(c){walk(c,m);});
  }
  var I=new Float32Array([1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1]);
  (scene.nodes||[]).forEach(function(n){walk(n,I);});
  if(!meshes.length) throw new Error("no mesh");
  var mn=[1e9,1e9,1e9],mx=[-1e9,-1e9,-1e9];
  meshes.forEach(function(me){for(var i=0;i<me.pos.length;i+=3){
    var v=[me.pos[i],me.pos[i+1],me.pos[i+2]];
    var w=[me.mat[0]*v[0]+me.mat[4]*v[1]+me.mat[8]*v[2]+me.mat[12],
           me.mat[1]*v[0]+me.mat[5]*v[1]+me.mat[9]*v[2]+me.mat[13],
           me.mat[2]*v[0]+me.mat[6]*v[1]+me.mat[10]*v[2]+me.mat[14]];
    for(var k=0;k<3;k++){mn[k]=Math.min(mn[k],w[k]);mx[k]=Math.max(mx[k],w[k]);}}});
  var center=[(mn[0]+mx[0])/2,(mn[1]+mx[1])/2,(mn[2]+mx[2])/2];
  var radius=Math.max(0.001,Math.hypot(mx[0]-mn[0],mx[1]-mn[1],mx[2]-mn[2])/2);
  var canvas=document.getElementById("c"),gl=canvas.getContext("webgl",{antialias:true,alpha:true});
  if(!gl) throw new Error("no webgl");
  document.getElementById("msg").style.display="none";
  var vs="attribute vec3 p;attribute vec3 n;uniform mat4 mvp;uniform mat4 nm;varying vec3 vn;"+
    "void main(){vn=normalize(mat3(nm[0].xyz,nm[1].xyz,nm[2].xyz)*n);gl_Position=mvp*vec4(p,1.0);}";
  var fs="precision mediump float;uniform vec4 col;varying vec3 vn;"+
    "void main(){vec3 L=normalize(vec3(0.5,0.8,0.6));float d=max(dot(normalize(vn),L),0.0);"+
    "float amb=0.35;gl_FragColor=vec4(col.rgb*(amb+0.75*d),col.a);}";
  function sh(t,s){var h=gl.createShader(t);gl.shaderSource(h,s);gl.compileShader(h);return h;}
  var prog=gl.createProgram();gl.attachShader(prog,sh(gl.VERTEX_SHADER,vs));gl.attachShader(prog,sh(gl.FRAGMENT_SHADER,fs));
  gl.linkProgram(prog);gl.useProgram(prog);
  var ext=gl.getExtension("OES_element_index_uint");
  meshes.forEach(function(me){
    me.pb=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,me.pb);gl.bufferData(gl.ARRAY_BUFFER,me.pos,gl.STATIC_DRAW);
    var nor=me.nor;
    if(!nor){nor=new Float32Array(me.pos.length);for(var i=0;i<nor.length;i+=3)nor[i+2]=1;}
    me.nb=gl.createBuffer();gl.bindBuffer(gl.ARRAY_BUFFER,me.nb);gl.bufferData(gl.ARRAY_BUFFER,nor,gl.STATIC_DRAW);
    if(me.idx){me.ib=gl.createBuffer();gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,me.ib);gl.bufferData(gl.ELEMENT_ARRAY_BUFFER,me.idx,gl.STATIC_DRAW);me.count=me.idx.length;}
    else me.count=me.pos.length/3;
  });
  var yaw=0.6,pitch=-0.35,dist=radius*3.2,auto=true;
  var pointers={},pinchD=0;
  canvas.addEventListener("pointerdown",function(e){pointers[e.pointerId]=[e.clientX,e.clientY];auto=false;canvas.setPointerCapture(e.pointerId);});
  canvas.addEventListener("pointermove",function(e){
    if(!pointers[e.pointerId])return;
    var prev=pointers[e.pointerId];pointers[e.pointerId]=[e.clientX,e.clientY];
    var ids=Object.keys(pointers);
    if(ids.length===2){
      var a=pointers[ids[0]],b=pointers[ids[1]],d=Math.hypot(a[0]-b[0],a[1]-b[1]);
      if(pinchD>0)dist=Math.min(radius*12,Math.max(radius*1.2,dist*pinchD/d));
      pinchD=d;
    }else{yaw+=(e.clientX-prev[0])*0.01;pitch=Math.max(-1.4,Math.min(1.4,pitch+(e.clientY-prev[1])*0.01));}
  });
  function up(e){delete pointers[e.pointerId];pinchD=0;}
  canvas.addEventListener("pointerup",up);canvas.addEventListener("pointercancel",up);
  canvas.addEventListener("wheel",function(e){e.preventDefault();auto=false;
    dist=Math.min(radius*12,Math.max(radius*1.2,dist*(e.deltaY>0?1.1:0.9)));},{passive:false});
  function persp(fov,asp,n,f){var t=1/Math.tan(fov/2);return new Float32Array([t/asp,0,0,0,0,t,0,0,0,0,(f+n)/(n-f),-1,0,0,2*f*n/(n-f),0]);}
  function rotX(a){var c=Math.cos(a),s=Math.sin(a);return new Float32Array([1,0,0,0,0,c,s,0,0,-s,c,0,0,0,0,1]);}
  function rotY(a){var c=Math.cos(a),s=Math.sin(a);return new Float32Array([c,0,-s,0,0,1,0,0,s,0,c,0,0,0,0,1]);}
  function trans(x,y,z){return new Float32Array([1,0,0,0,0,1,0,0,0,0,1,0,x,y,z,1]);}
  var uMvp=gl.getUniformLocation(prog,"mvp"),uNm=gl.getUniformLocation(prog,"nm"),uCol=gl.getUniformLocation(prog,"col");
  var aP=gl.getAttribLocation(prog,"p"),aN=gl.getAttribLocation(prog,"n");
  function frame(){
    var dpr=Math.min(2,window.devicePixelRatio||1);
    var w=canvas.clientWidth*dpr,h=canvas.clientHeight*dpr;
    if(canvas.width!==w||canvas.height!==h){canvas.width=w;canvas.height=h;}
    gl.viewport(0,0,w,h);
    gl.clearColor(0.063,0.063,0.078,1);gl.clear(gl.COLOR_BUFFER_BIT|gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST);
    if(auto)yaw+=0.008;
    // glTF is Y-up; forma models are Z-up in the script but exported Y-up, so plain orbit works.
    var view=matMul(trans(0,0,-dist),matMul(rotX(pitch),rotY(yaw)));
    view=matMul(view,trans(-center[0],-center[1],-center[2]));
    var proj=persp(0.8,w/h,radius/50,radius*50);
    meshes.forEach(function(me){
      var model=matMul(view,me.mat);
      gl.uniformMatrix4fv(uMvp,false,matMul(proj,model));
      gl.uniformMatrix4fv(uNm,false,model);
      gl.uniform4fv(uCol,me.col);
      gl.bindBuffer(gl.ARRAY_BUFFER,me.pb);gl.enableVertexAttribArray(aP);gl.vertexAttribPointer(aP,3,gl.FLOAT,false,0,0);
      gl.bindBuffer(gl.ARRAY_BUFFER,me.nb);gl.enableVertexAttribArray(aN);gl.vertexAttribPointer(aN,3,gl.FLOAT,false,0,0);
      if(me.idx){gl.bindBuffer(gl.ELEMENT_ARRAY_BUFFER,me.ib);gl.drawElements(gl.TRIANGLES,me.count,gl.UNSIGNED_INT,0);}
      else gl.drawArrays(gl.TRIANGLES,0,me.count);
    });
    requestAnimationFrame(frame);
  }
  frame();
}).catch(function(e){document.getElementById("msg").textContent="3D preview could not load: "+e.message;});
</script>"""
