package com.apple.android.music

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.collect
import kotlin.math.roundToInt

@Immutable
data class Fold(val bounds:Rect,val vertical:Boolean,val halfOpened:Boolean,
                        val separating:Boolean,val occluding:Boolean)
internal enum class Posture { Normal, Flat, Book, Tabletop }
internal val Fold?.posture:Posture get()=when{
    this==null -> Posture.Normal
    !separating -> Posture.Flat
    vertical -> Posture.Book
    else -> Posture.Tabletop
}
internal val LocalNLFold = compositionLocalOf<Fold?>{null}
internal object DebugFold {
    // null means use actual hardware; Normal explicitly simulates no fold.
    var simulation by mutableStateOf<Posture?>(null)
    var position by mutableFloatStateOf(.5f)
    var tabletopStyle by mutableStateOf("歌词")
    var actual by mutableStateOf<Fold?>(null)
    var effective by mutableStateOf<Fold?>(null)
}
@Composable
internal fun FoldWindowHost(content:@Composable ()->Unit) {
    val activity=LocalActivity.current as? ComponentActivity
    var actual by remember{mutableStateOf<Fold?>(null)}
    LaunchedEffect(activity){
        if(activity==null)return@LaunchedEffect
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED){
            try{
                WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect{ info ->
                    val f=info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
                    actual=f?.let{
                        val b=it.bounds
                        val vertical=it.orientation==FoldingFeature.Orientation.VERTICAL
                        val right=if(vertical) maxOf(b.right,b.left+1) else b.right
                        val bottom=if(vertical)b.bottom else maxOf(b.bottom,b.top+1)
                        Fold(Rect(b.left.toFloat(),b.top.toFloat(),right.toFloat(),bottom.toFloat()),
                            vertical,it.state==FoldingFeature.State.HALF_OPENED,it.isSeparating,
                            it.occlusionType==FoldingFeature.OcclusionType.FULL)
                    }
                }
            }catch(c:kotlinx.coroutines.CancellationException){throw c}
            catch(e:Exception){RuntimeLog.error("fold","WindowManager unavailable",e)}
            catch(e:LinkageError){RuntimeLog.error("fold","WindowManager linkage error",e)}
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()){
        val density=LocalDensity.current
        val w=with(density){maxWidth.toPx()}
        val h=with(density){maxHeight.toPx()}
        val at=DebugFold.position.coerceIn(.3f,.7f)
        val effective=when(DebugFold.simulation){
            null->actual
            Posture.Normal->null
            Posture.Flat->Fold(Rect(w*at,0f,w*at+1,h),true,false,false,false)
            Posture.Book->Fold(Rect(w*at,0f,w*at+1,h),true,true,true,false)
            Posture.Tabletop->Fold(Rect(0f,h*at,w,h*at+1),false,true,true,false)
        }
        SideEffect{DebugFold.actual=actual;DebugFold.effective=effective}
        CompositionLocalProvider(LocalNLFold provides effective,content=content)
    }
}

/** Same window-intersection algorithm as myMusic FoldSplit. Primary content stays composed
 * when posture changes. Only the secondary pane is introduced/removed. */
@Composable
internal fun FoldMainLayout(modifier:Modifier=Modifier,
                            secondary:@Composable ()->Unit,
                            content:@Composable BoxScope.()->Unit){
    val anchor=rememberFoldAnchor()
    val fold=LocalNLFold.current
    val density=LocalDensity.current
    val split=if(fold?.separating==true)anchor.split(fold,with(density){FoldMargin.toPx()},with(density){96.dp.toPx()}) else null
    Layout(modifier=modifier.foldAnchor(anchor),content={
        Box(Modifier.fillMaxSize(),content=content)
        if(split!=null)Box(Modifier.fillMaxSize().safeDrawingPadding().padding(10.dp)){secondary()}
    }){measurables,constraints->
        val w=constraints.maxWidth;val h=constraints.maxHeight
        if(split==null||measurables.size!=2||!constraints.hasBoundedWidth||!constraints.hasBoundedHeight){
            val p=measurables[0].measure(constraints)
            layout(p.width,p.height){p.place(0,0)}
        }else if(split.vertical){
            val first=split.firstEnd.roundToInt().coerceIn(0,w)
            val second=split.secondStart.roundToInt().coerceIn(first,w)
            val p=measurables[0].measure(Constraints.fixed(first,h))
            val q=measurables[1].measure(Constraints.fixed(w-second,h))
            layout(w,h){p.place(0,0);q.place(second,0)}
        }else{
            // Primary browsing goes on the upper display; bottom screen contains controls.
            val first=split.firstEnd.roundToInt().coerceIn(0,h)
            val second=split.secondStart.roundToInt().coerceIn(first,h)
            val p=measurables[0].measure(Constraints.fixed(w,first))
            val q=measurables[1].measure(Constraints.fixed(w,h-second))
            layout(w,h){p.place(0,0);q.place(0,second)}
        }
    }
}
