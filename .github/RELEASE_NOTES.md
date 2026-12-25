## 1v1Arena 1.3.0

Tek jar, 1.16 - 1.21.x arasi tum Spigot/Paper surumleri (26.x'te de calisir), Java 8+.

Kurulum: `1v1Arena-1.3.0.jar` dosyasini `plugins` klasorune at, eski jar'i sil. Mevcut `arenas.yml` ve `config.yml` aynen calisir. Klan, RoseAC ve HubThat kuruluysa kendiliginden baglanir.

Eski arenalar icin bir kez `/1v1 yedek al <isim>` yazman onerilir (kalici yedek).

**Arena yedegi**
- Her mac basinda arena yedeklenir, mac bitince yalnizca degisen bloklar geri konur. Sunucu mac sirasinda cokerse arena acilista duzelir.
- `/1v1 yedek al <isim>` ve `/1v1 yedek yukle <isim>` ile kalici yedek.
- Macta konulan sandik ve shulker icindekilerle sahibine doner. Kirilan arena blogu item vermez.

**Klan (ClanSwordPlugin)**
- Ayni klandan ya da dost klanlardan iki oyuncu girerse mac baslamaz, kapilar kapanmaz. Alt baslikta saniye saniye geri sayar; 60 saniyede biri cikmazsa ikisi de olur. Bu arada klan bagi biterse mac kendiliginden baslar.

**RoseAC ve HubThat**
- Mactaki oyuncu hile kontrolune cekilince mac hemen biter: kontroldekine dokunulmaz, rakibi HubThat spawn'ina gider.
- Kontrol iptal edilince oyuncu arenanin icine geri konmaz.
- `/1v1 setspawn` yapilmamissa mac sonunda HubThat spawn'i kullanilir.

**Duzeltilen hatalar**
- Arenaya nether portali kurup kacilabiliyordu.
- Arenanin altina ya da ustune isinlanip saklanilabiliyordu; bir sekilde disari cikan dovuscu artik bir saniye icinde geri konur.
- Disaridaki oyuncu dovuscuye ok atabiliyor, dovuscu disaridakine vurabiliyordu.
- Dovusculer arenanin disindaki bloklari kirip koyabiliyordu; su, lav ve patlama disari tasabiliyordu.
- Gizli (vanish) yetkili arenadan gecince maca katiliyordu.
- `/fly` acikken maca girilebiliyordu.
- Mac yokken herkes arenanin bloklarini kirabiliyordu.
- Cakisan arenalar olusturulabiliyordu.

**Performans**
- Hareket olaylari butun arenalari dolasmaz, arena chunk dizininden bulunur. Mac yokken blok, patlama ve sivi olaylari hemen cikar.
- Yedekleme ayri thread'de calisir, blok koyma tik basina 3 ms ile sinirlidir (`yedek.tik-basina-ms`).
