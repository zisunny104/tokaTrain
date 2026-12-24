# 操作圖解

## 道岔

扳動前後：綠色是通的方向，牌面 `▶` 跟著換。列車接近或停在道岔上時鎖住。

![道岔扳動與鎖定](images/switch.svg)

設定三步驟（管理員）：

![道岔設定](images/switch-setup.svg)

1. 牌子四行，用拉丁字母輸入：`train`、`switch ximen-n`、`ximen`、`depot`。牌面會轉成伺服器語言的文字。
2. 站在道岔上輸入 `/train switch add [編號]`。
3. 60 秒內右鍵牌子與拉桿。

`/train switch list` 查看，`/train switch remove <編號>` 取消。紅石線路的訊號不受鎖定限制。

### 牌子上的代號

| 輸入 | 顯示 |
| --- | --- |
| `n`、`s`、`e`、`w` | 往北、往南、往東、往西 |
| `main`、`branch`、`siding` | 往正線、往支線、往側線 |
| `depot`、`yard` | 往車庫、往車場 |

自己的地名加在 `plugins/tokaTrain/lang/zh-TW.yml`（其他語言加在對應的檔案），再輸入 `/train reload`：

```yaml
place:
  ximen: 西門
  ximen-n: 西門北
```

沒有登記的字照原樣顯示，也可以直接寫中文。呼叫牌的路線名稱用同一份對照。

## 呼叫礦車

牌子四行：`cart`、節數、開往方向、路線名稱（後兩行可空）。紅色充能鐵軌是車站，列車中點停在中央。

![呼叫牌與車站](images/call-sign.svg)

要指定停靠位置，站在鐵軌上輸入 `/cart bind` 再點牌子。

## 併結與解編

同一直線、車端相鄰、車身同長才能併結。併結後只有兩端能開車。

![併結](images/coupling.svg)

駕駛台「併結」「解編」，或 `/train couple`、`/train uncouple`。
