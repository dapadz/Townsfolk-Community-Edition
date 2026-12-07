import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run from the project root using java tools/VillageArtReview.java. Only writes to build/. */
public final class VillageArtReview {
    private static final Path ROOT = Path.of("src/main/resources/assets/townsfolk/textures");
    private static final int WIDTH = 1900, HEIGHT = 1470;
    private static final int INK=0xfffef6, FADED=0xb3caca, MINT=0x96d8cc, GOLD=0xffd681;
    private static final int BACK=0x0d1d23, FRAME=0x36505a, PANEL=0x152c34, ALT=0x192f38;
    private final BufferedImage page = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
    private final Graphics2D g = page.createGraphics();
    private record Row(String building,String job,String title,String profession) {}
    private record Icon(String key,String text) {}
    private static final Row[] ROWS = {
        new Row("farm","farmer","Ферма","Фермер"),
        new Row("mill","miller","Мельница","Мельник"),
        new Row("bakery","baker","Пекарня","Пекарь"),
        new Row("orchard","gardener","Фруктовый сад","Садовник"),
        new Row("vineyard","vine_grower","Виноградник","Виноградарь"),
        new Row("winery","winemaker","Винодельня","Винодел"),
        new Row("brewery","brewer","Пивоварня","Пивовар"),
        new Row("chicken_coop","poultry_keeper","Птичник","Птицевод"),
        new Row("cheese_dairy","cheesemaker","Сыроварня","Сыродел")
    };
    private static final Icon[] GOODS = {
        new Icon("grapes","Виноград"), new Icon("hops","Хмель"), new Icon("flour","Мука"),
        new Icon("cheese","Сыр"), new Icon("butter","Масло"),
        new Icon("wine","Вино"), new Icon("mug_of_beer","Кружка пива"), new Icon("mulled_wine","Глинтвейн"),
        new Icon("midsummer_punch","Летний пунш"), new Icon("yogurt","Йогурт"),
        new Icon("harvest_loaf","Каравай"), new Icon("hot_cross_bun","Булочка"), new Icon("honey_cake","Медовый пирог"),
        new Icon("soul_cake","Печенье"), new Icon("mince_pie","Пирожок"),
        new Icon("fried_egg","Яичница"), new Icon("roast_goose","Жареный гусь"), new Icon("toffee_apple","Яблоко в карамели"),
        new Icon("cream","Сливки"), new Icon("cottage_cheese","Творог")
    };

    private void rect(int color,int x,int y,int w,int h) {
        g.setColor(new Color(color));
        g.fillRect(x,y,w,h);
    }

    private void text(String label,int color,int x,int y,int size,boolean bold,boolean center) {
        g.setColor(new Color(color));
        g.setFont(new Font(Font.SANS_SERIF,bold ? Font.BOLD : Font.PLAIN,size));
        g.drawString(label,center ? x-g.getFontMetrics().stringWidth(label)/2 : x,y);
    }

    private void panel(int x,int y,int w,int h) {
        rect(FRAME,x,y,w,h);
        rect(PANEL,x+2,y+2,w-4,h-4);
    }

    private BufferedImage asset(String name) throws IOException {
        return ImageIO.read(ROOT.resolve(name+".png").toFile());
    }

    private void icon(String path,int centerX,int centerY,int size) throws IOException {
        var sprite=asset(path);
        g.drawImage(sprite,centerX-size/2,centerY-size/2,size,size,null);
    }

    private void face(BufferedImage outfit,int x,int y,int u,int v,int w,int h,boolean flipped) {
        g.drawImage(outfit,x,y,x+w,y+h,flipped ? u+w : u,v,flipped ? u : u+w,v+h,null);
    }

    // Sample the front and back rectangles defined in TownsfolkModel. No head or skin needed here.
    private void uniform(String role,int variant,int x,int y,boolean back) throws IOException {
        var outfit=asset("entity/townsfolk/outfit/"+role+(variant==0 ? "" : "_"+variant));
        int left=back ? x : x+48, right=back ? x+48 : x;
        face(outfit,x+16,y,back ? 144 : 88,104,32,48,false);
        face(outfit,right,y,back ? 208 : 176,16,16,36,false);
        face(outfit,left,y,back ? 48 : 16,144,16,36,true);
        face(outfit,x+(back ? 32 : 16),y+48,back ? 112 : 80,168,16,48,false);
        face(outfit,x+(back ? 16 : 32),y+48,back ? 176 : 144,168,16,48,true);
    }

    private void table() throws IOException {
        int x=36,y=142,w=950;
        panel(x,y,w,1246);
        text("Здания и профессии",INK,x+25,y+46,30,true,false);
        text("Эмблема",MINT,x+290,y+90,19,true,true);
        text("Контракт",MINT,x+406,y+90,19,true,true);
        text("Три варианта формы",MINT,x+647,y+90,19,true,true);
        text("Спина",MINT,x+875,y+90,19,true,true);
        for (int i=0;i<ROWS.length;i++) {
            var row=ROWS[i];
            int top=y+110+i*126;
            rect(i%2==0 ? ALT : PANEL,x+2,top,w-4,125);
            rect(FRAME,x+2,top,w-4,1);
            text(row.title,INK,x+25,top+57,24,true,false);
            text(row.profession,FADED,x+25,top+88,21,false,false);
            icon("item/emblem_"+row.building,x+290,top+63,64);
            icon("item/contract_"+row.job,x+406,top+63,64);
            for (int v=0;v<3;v++) uniform(row.job,v,x+510+v*105,top+15,false);
            rect(FRAME,x+812,top+18,1,90);
            uniform(row.job,0,x+843,top+15,true);
        }
    }

    private void plants() throws IOException {
        int x=1008,y=142,w=856;
        panel(x,y,w,500);
        text("От семян до урожая",INK,x+24,y+46,30,true,false);
        String[] columns={"Семена","Всход","Рост","Цветение","Спелость"};
        for (int i=0;i<columns.length;i++) text(columns[i],MINT,x+219+i*141,y+90,19,true,true);
        Icon[] plants={new Icon("grape","Виноград"),new Icon("hop","Хмель"),new Icon("flower","Цветы")};
        for (int i=0;i<plants.length;i++) {
            int top=y+110+i*129;
            var p=plants[i];
            rect(i%2==0 ? ALT : PANEL,x+2,top,w-4,128);
            rect(FRAME,x+2,top,w-4,1);
            text(p.text,INK,x+24,top+73,23,true,false);
            icon("item/"+p.key+"_seeds",x+219,top+64,80);
            for (int age=0;age<4;age++) {
                int center=x+360+age*141;
                icon("block/"+p.key+"_crop_"+age,center,top+61,96);
                rect(0x926443,center-48,top+109,96,6);
                rect(0xc49668,center-48,top+109,96,2);
            }
        }
    }

    private void goods() throws IOException {
        int x=1008,y=664,w=856;
        panel(x,y,w,724);
        text("Продукты и напитки",INK,x+24,y+46,30,true,false);
        for (int i=0;i<GOODS.length;i++) {
            int center=x+89+(i%5)*170;
            int top=y+69+(i/5)*163;
            if (i%5==0) rect(FRAME,x+2,top,w-4,1);
            icon("item/"+GOODS[i].key,center,top+65,96);
            text(GOODS[i].text,INK,center,top+140,i==17 ? 16 : 19,false,true);
        }
    }

    private void write() throws IOException {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        rect(BACK,0,0,WIDTH,HEIGHT);
        rect(GOLD,36,37,5,75);
        text("T O W N S F O L K",GOLD,62,54,20,true,false);
        text("От поля до таверны",INK,60,106,46,true,false);
        text("Эмблемы и контракты",FADED,1100,72,22,false,false);
        text("64 × 64",INK,1100,104,24,true,false);
        text("Одежда",FADED,1435,72,22,false,false);
        text("256 × 256",INK,1435,104,24,true,false);
        text("Предметы и ростки",FADED,1632,72,22,false,false);
        text("16 × 16",INK,1632,104,24,true,false);
        table();
        plants();
        goods();
        text("Текстуры Townsfolk",GOLD,36,1438,21,true,false);
        text("Увеличение целыми пикселями  ·  Форма показана спереди и со спины без модели жителя",FADED,291,1438,20,false,false);
        g.dispose();
        Files.createDirectories(Path.of("build"));
        ImageIO.write(page,"PNG",Path.of("build/harvest-art.png").toFile());
    }
    public static void main(String[] args) throws IOException { new VillageArtReview().write(); }
}
