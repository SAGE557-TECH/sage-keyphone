package com.sage.keyphone.ui.onboarding

import android.content.Context
import android.provider.ContactsContract
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sage.keyphone.util.QuickContact
import com.sage.keyphone.util.QuickContacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 引导里的「常用联系人」步骤（v1.3.2）。
 *
 * 为什么放在引导里：老人第一次装上这个应用时，最需要的就是「按 1 就能打给儿子」。
 * 等他自己摸索到设置里去找，多半不会去。所以第一次就把这件事办掉，想跳过也行。
 *
 * 交互用触摸而不是软键：引导页本来就是触摸向导（按钮、勾选框），
 * 这一页保持一致，老人点到谁就是谁，比在引导里再教一遍方向键省事。
 */
@Composable
fun QuickContactsPage() {
    val context = LocalContext.current
    var bound by remember { mutableStateOf<List<QuickContact>>(QuickContacts.load(context)) }
    var pickingSlot by remember { mutableStateOf(0) }
    var candidates by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    // 读通讯录放在 IO：有的机器上几千条联系人，主线程读会卡住整个引导
    LaunchedEffect(pickingSlot) {
        if (pickingSlot == 0) return@LaunchedEffect
        candidates = withContext(Dispatchers.IO) { readPhoneContacts(context) }
        loaded = true
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (pickingSlot == 0) {
            Text(
                text = "设几个常用号码",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "待机时按一下数字键就能看到是谁，再按绿键拨出。不用长按，也不用进通讯录翻。",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 14.sp,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(16.dp))

            for (slot in 1..QuickContacts.SLOTS) {
                val item = bound.firstOrNull { it.slot == slot }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                        .clickable { pickingSlot = slot }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "$slot   ${item?.name ?: "点这里选人"}",
                        color = if (item == null) Color.White.copy(alpha = 0.55f) else Color.White,
                        fontSize = 16.sp,
                        fontWeight = if (item == null) FontWeight.Normal else FontWeight.Bold
                    )
                    Text(
                        text = item?.number ?: "+",
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "现在不设也行，之后在「设置 → 常用联系人」里随时能改。",
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 12.sp
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "给 $pickingSlot 号选一个人",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "返回",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                    modifier = Modifier
                        .clickable { pickingSlot = 0 }
                        .padding(8.dp)
                )
            }
            Spacer(Modifier.height(10.dp))

            if (!loaded) {
                Text("正在读取通讯录…", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            } else if (candidates.isEmpty()) {
                Text(
                    text = "通讯录里没有可用的号码，先跳过吧",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 14.sp
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    candidates.forEach { (name, number) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                .clickable {
                                    bound = QuickContacts.bind(context, pickingSlot, name, number)
                                    pickingSlot = 0
                                    loaded = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(name, color = Color.White, fontSize = 15.sp)
                            Text(
                                number,
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 读取有号码的联系人，按名字排序；失败返回空表（引导里不能因为读不到就崩） */
private fun readPhoneContacts(context: Context): List<Pair<String, String>> = runCatching {
    val result = mutableListOf<Pair<String, String>>()
    val seen = HashSet<String>()
    context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        ),
        null,
        null,
        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
    )?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
        val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
        while (cursor.moveToNext() && result.size < 200) {
            val name = cursor.getString(nameIndex)?.trim().orEmpty()
            val number = cursor.getString(numberIndex)?.replace(" ", "")?.trim().orEmpty()
            if (number.isEmpty()) continue
            // 同一个人可能有多个号码，这里只取第一个，避免列表里全是同一个名字
            if (!seen.add(name)) continue
            result += name.ifEmpty { number } to number
        }
    }
    result
}.getOrDefault(emptyList())
