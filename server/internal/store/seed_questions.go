package store

import "familyguard/server/internal/model"

// SeedQuestionBank 内置一年级到高三的初始题库（数学 / 语文 / 英语，共 144 题）。
// 题库可在后台「题库」页手动增删，或粘贴 JSON 批量导入；
// EnsureSeedQuestions 按「年级+题干」去重，升级版本新增的题目会自动补齐。
func SeedQuestionBank() []model.BankQuestion {
	base := []model.BankQuestion{
		// 一年级
		{Grade: 1, Subject: "数学", Title: "3 + 5 = ?", Options: []string{"6", "7", "8", "9"}, AnswerIndex: 2},
		{Grade: 1, Subject: "数学", Title: "10 - 4 = ?", Options: []string{"5", "6", "7", "8"}, AnswerIndex: 1},
		{Grade: 1, Subject: "语文", Title: "“大”的反义词是？", Options: []string{"小", "多", "高", "远"}, AnswerIndex: 0},
		{Grade: 1, Subject: "语文", Title: "“日”字共有几笔？", Options: []string{"3", "4", "5", "6"}, AnswerIndex: 1},
		{Grade: 1, Subject: "英语", Title: "“红色”的英文是？", Options: []string{"red", "blue", "green", "yellow"}, AnswerIndex: 0},
		{Grade: 1, Subject: "英语", Title: "apple 的意思是？", Options: []string{"苹果", "香蕉", "橙子", "葡萄"}, AnswerIndex: 0},

		// 二年级
		{Grade: 2, Subject: "数学", Title: "7 × 8 = ?", Options: []string{"54", "56", "58", "64"}, AnswerIndex: 1},
		{Grade: 2, Subject: "数学", Title: "36 ÷ 6 = ?", Options: []string{"5", "6", "7", "8"}, AnswerIndex: 1},
		{Grade: 2, Subject: "语文", Title: "“明”字由哪两个字组成？", Options: []string{"日、月", "目、月", "日、门", "月、月"}, AnswerIndex: 0},
		{Grade: 2, Subject: "语文", Title: "“春眠不觉晓”的下一句是？", Options: []string{"处处闻啼鸟", "夜来风雨声", "花落知多少", "床前明月光"}, AnswerIndex: 0},
		{Grade: 2, Subject: "英语", Title: "“书”的英文是？", Options: []string{"book", "look", "cook", "foot"}, AnswerIndex: 0},
		{Grade: 2, Subject: "英语", Title: "two + three = ?", Options: []string{"four", "five", "six", "seven"}, AnswerIndex: 1},

		// 三年级
		{Grade: 3, Subject: "数学", Title: "25 × 4 = ?", Options: []string{"90", "100", "110", "120"}, AnswerIndex: 1},
		{Grade: 3, Subject: "数学", Title: "一个小时有多少分钟？", Options: []string{"30", "45", "60", "100"}, AnswerIndex: 2},
		{Grade: 3, Subject: "语文", Title: "“亡羊补牢”的意思是？", Options: []string{"出了问题及时补救", "羊丢了不管", "专心修补羊圈", "把羊全部卖掉"}, AnswerIndex: 0},
		{Grade: 3, Subject: "语文", Title: "“碧玉妆成一树高”写的是？", Options: []string{"柳树", "松树", "梅花", "桃花"}, AnswerIndex: 0},
		{Grade: 3, Subject: "英语", Title: "“星期一”的英文是？", Options: []string{"Monday", "Tuesday", "Sunday", "Saturday"}, AnswerIndex: 0},
		{Grade: 3, Subject: "英语", Title: "I ___ a student.", Options: []string{"am", "is", "are", "be"}, AnswerIndex: 0},

		// 四年级
		{Grade: 4, Subject: "数学", Title: "125 × 8 = ?", Options: []string{"800", "900", "1000", "1200"}, AnswerIndex: 2},
		{Grade: 4, Subject: "数学", Title: "长方形长 6cm、宽 4cm，面积是？", Options: []string{"10 平方厘米", "20 平方厘米", "24 平方厘米", "28 平方厘米"}, AnswerIndex: 2},
		{Grade: 4, Subject: "语文", Title: "“胸有成竹”比喻？", Options: []string{"做事前已有把握", "胸中装着竹子", "身体强壮", "喜欢画竹子"}, AnswerIndex: 0},
		{Grade: 4, Subject: "语文", Title: "《题西林壁》的作者是？", Options: []string{"苏轼", "李白", "杜甫", "白居易"}, AnswerIndex: 0},
		{Grade: 4, Subject: "英语", Title: "“图书馆”的英文是？", Options: []string{"library", "laboratory", "factory", "hospital"}, AnswerIndex: 0},
		{Grade: 4, Subject: "英语", Title: "She ___ to school every day.", Options: []string{"go", "goes", "going", "went"}, AnswerIndex: 1},

		// 五年级
		{Grade: 5, Subject: "数学", Title: "0.25 等于几分之几？", Options: []string{"二分之一", "四分之一", "五分之一", "五分之二"}, AnswerIndex: 1},
		{Grade: 5, Subject: "数学", Title: "三角形内角和是多少度？", Options: []string{"90 度", "180 度", "270 度", "360 度"}, AnswerIndex: 1},
		{Grade: 5, Subject: "语文", Title: "“刻舟求剑”告诉我们？", Options: []string{"事物在变化，不能死守旧法", "要善于造船", "剑比船重要", "要记住掉落的位置"}, AnswerIndex: 0},
		{Grade: 5, Subject: "语文", Title: "“莫愁前路无知己”的下一句？", Options: []string{"天下谁人不识君", "西出阳关无故人", "天涯若比邻", "不及汪伦送我情"}, AnswerIndex: 0},
		{Grade: 5, Subject: "英语", Title: "“昨天”的英文是？", Options: []string{"today", "tomorrow", "yesterday", "tonight"}, AnswerIndex: 2},
		{Grade: 5, Subject: "英语", Title: "There ___ some milk in the glass.", Options: []string{"is", "are", "be", "am"}, AnswerIndex: 0},

		// 六年级
		{Grade: 6, Subject: "数学", Title: "半径 2cm 的圆，周长约是多少？", Options: []string{"6.28cm", "12.56cm", "3.14cm", "25.12cm"}, AnswerIndex: 1},
		{Grade: 6, Subject: "数学", Title: "甲数是 20，乙数比甲数多 25%，乙数是？", Options: []string{"22", "24", "25", "30"}, AnswerIndex: 2},
		{Grade: 6, Subject: "语文", Title: "“落红不是无情物”的下一句？", Options: []string{"化作春泥更护花", "一枝红杏出墙来", "万紫千红总是春", "霜叶红于二月花"}, AnswerIndex: 0},
		{Grade: 6, Subject: "语文", Title: "“负荆请罪”的主角是？", Options: []string{"廉颇", "蔺相如", "赵括", "荆轲"}, AnswerIndex: 0},
		{Grade: 6, Subject: "英语", Title: "“医生”的英文是？", Options: []string{"doctor", "teacher", "driver", "farmer"}, AnswerIndex: 0},
		{Grade: 6, Subject: "英语", Title: "He is good ___ playing basketball.", Options: []string{"at", "in", "on", "for"}, AnswerIndex: 0},

		// 初一
		{Grade: 7, Subject: "数学", Title: "(-3) + 5 = ?", Options: []string{"-8", "-2", "2", "8"}, AnswerIndex: 2},
		{Grade: 7, Subject: "数学", Title: "若 2x - 3 = 7，则 x = ?", Options: []string{"2", "3", "5", "10"}, AnswerIndex: 2},
		{Grade: 7, Subject: "语文", Title: "“海内存知己”的下一句？", Options: []string{"天涯若比邻", "天下谁人不识君", "西出阳关无故人", "江春入旧年"}, AnswerIndex: 0},
		{Grade: 7, Subject: "语文", Title: "《论语》记录的是谁及其弟子的言行？", Options: []string{"孔子", "孟子", "老子", "庄子"}, AnswerIndex: 0},
		{Grade: 7, Subject: "英语", Title: "“有趣的”英文是？", Options: []string{"interesting", "boring", "difficult", "similar"}, AnswerIndex: 0},
		{Grade: 7, Subject: "英语", Title: "They ___ football now.", Options: []string{"play", "plays", "are playing", "played"}, AnswerIndex: 2},

		// 初二
		{Grade: 8, Subject: "数学", Title: "计算 (a²)³ = ?", Options: []string{"a⁵", "a⁶", "a⁸", "a⁹"}, AnswerIndex: 1},
		{Grade: 8, Subject: "数学", Title: "直角三角形两直角边为 3 和 4，斜边是？", Options: []string{"5", "6", "7", "25"}, AnswerIndex: 0},
		{Grade: 8, Subject: "语文", Title: "“先天下之忧而忧”出自？", Options: []string{"《岳阳楼记》", "《醉翁亭记》", "《小石潭记》", "《桃花源记》"}, AnswerIndex: 0},
		{Grade: 8, Subject: "语文", Title: "“不刊之论”的意思是？", Options: []string{"不可改动的精当言论", "不能刊登的言论", "没有价值的言论", "尚未发表的言论"}, AnswerIndex: 0},
		{Grade: 8, Subject: "英语", Title: "He ___ in Beijing since 2010.", Options: []string{"lives", "lived", "has lived", "is living"}, AnswerIndex: 2},
		{Grade: 8, Subject: "英语", Title: "“环境”的英文是？", Options: []string{"environment", "equipment", "experience", "experiment"}, AnswerIndex: 0},

		// 初三
		{Grade: 9, Subject: "数学", Title: "方程 x² - 5x + 6 = 0 的解是？", Options: []string{"2 和 3", "-2 和 -3", "1 和 6", "-1 和 -6"}, AnswerIndex: 0},
		{Grade: 9, Subject: "数学", Title: "抛物线 y = (x-1)² + 2 的顶点是？", Options: []string{"(1, 2)", "(-1, 2)", "(1, -2)", "(2, 1)"}, AnswerIndex: 0},
		{Grade: 9, Subject: "语文", Title: "“醉翁之意不在酒”的下一句？", Options: []string{"在乎山水之间也", "得之心而寓之酒也", "山水之乐也", "而年又最高"}, AnswerIndex: 0},
		{Grade: 9, Subject: "语文", Title: "《故乡》的作者是？", Options: []string{"鲁迅", "老舍", "巴金", "茅盾"}, AnswerIndex: 0},
		{Grade: 9, Subject: "英语", Title: "If it ___ tomorrow, we will stay at home.", Options: []string{"rain", "rains", "will rain", "rained"}, AnswerIndex: 1},
		{Grade: 9, Subject: "英语", Title: "“实现”的英文是？", Options: []string{"achieve", "receive", "believe", "relieve"}, AnswerIndex: 0},

		// 高一
		{Grade: 10, Subject: "数学", Title: "函数 f(x)=x² 在 x=2 处的导数是？", Options: []string{"2", "4", "8", "1"}, AnswerIndex: 1},
		{Grade: 10, Subject: "数学", Title: "sin30° 的值是？", Options: []string{"1/2", "√2/2", "√3/2", "1"}, AnswerIndex: 0},
		{Grade: 10, Subject: "语文", Title: "“锲而不舍，金石可镂”出自？", Options: []string{"《劝学》", "《师说》", "《论语》", "《孟子》"}, AnswerIndex: 0},
		{Grade: 10, Subject: "语文", Title: "《雷雨》的作者是？", Options: []string{"曹禺", "老舍", "郭沫若", "田汉"}, AnswerIndex: 0},
		{Grade: 10, Subject: "英语", Title: "The book ___ by many students.", Options: []string{"is read", "reads", "reading", "read"}, AnswerIndex: 0},
		{Grade: 10, Subject: "英语", Title: "“机会”的英文是？", Options: []string{"opportunity", "operation", "organization", "occupation"}, AnswerIndex: 0},

		// 高二
		{Grade: 11, Subject: "数学", Title: "等差数列 2, 5, 8, … 的第 10 项是？", Options: []string{"26", "29", "32", "35"}, AnswerIndex: 1},
		{Grade: 11, Subject: "数学", Title: "log₂8 = ?", Options: []string{"2", "3", "4", "8"}, AnswerIndex: 1},
		{Grade: 11, Subject: "语文", Title: "“路漫漫其修远兮”的下一句？", Options: []string{"吾将上下而求索", "吾将远走而高飞", "长太息以掩涕兮", "哀民生之多艰"}, AnswerIndex: 0},
		{Grade: 11, Subject: "语文", Title: "《红楼梦》的作者是？", Options: []string{"曹雪芹", "吴承恩", "施耐庵", "罗贯中"}, AnswerIndex: 0},
		{Grade: 11, Subject: "英语", Title: "Hardly ___ the room when the phone rang.", Options: []string{"he had entered", "had he entered", "he entered", "did he enter"}, AnswerIndex: 1},
		{Grade: 11, Subject: "英语", Title: "“证据”的英文是？", Options: []string{"evidence", "experience", "essence", "absence"}, AnswerIndex: 0},

		// 高三
		{Grade: 12, Subject: "数学", Title: "∫₀¹ 2x dx = ?", Options: []string{"0", "1", "2", "4"}, AnswerIndex: 1},
		{Grade: 12, Subject: "数学", Title: "抛物线 y² = 4x 的焦点坐标是？", Options: []string{"(1, 0)", "(2, 0)", "(0, 1)", "(0, 2)"}, AnswerIndex: 0},
		{Grade: 12, Subject: "语文", Title: "“人生自古谁无死”的下一句？", Options: []string{"留取丹心照汗青", "零丁洋里叹零丁", "山河破碎风飘絮", "身世浮沉雨打萍"}, AnswerIndex: 0},
		{Grade: 12, Subject: "语文", Title: "《老人与海》的作者是？", Options: []string{"海明威", "马尔克斯", "雨果", "托尔斯泰"}, AnswerIndex: 0},
		{Grade: 12, Subject: "英语", Title: "It is high time that we ___ action.", Options: []string{"take", "took", "will take", "have taken"}, AnswerIndex: 1},
		{Grade: 12, Subject: "英语", Title: "“可持续的”英文是？", Options: []string{"sustainable", "suitable", "sufficient", "substantial"}, AnswerIndex: 0},

		// ===== 扩充题（每年级 +6，共 144 题） =====
		// 一年级
		{Grade: 1, Subject: "数学", Title: "2 + 7 = ?", Options: []string{"8", "9", "10", "11"}, AnswerIndex: 1},
		{Grade: 1, Subject: "数学", Title: "15 - 6 = ?", Options: []string{"7", "8", "9", "10"}, AnswerIndex: 2},
		{Grade: 1, Subject: "语文", Title: "“水”字的读音是？", Options: []string{"shuǐ", "shuī", "shuì", "shuǒ"}, AnswerIndex: 0},
		{Grade: 1, Subject: "语文", Title: "“一、二、三”后面的数字是？", Options: []string{"四", "五", "六", "七"}, AnswerIndex: 0},
		{Grade: 1, Subject: "英语", Title: "“狗”的英文是？", Options: []string{"dog", "cat", "bird", "fish"}, AnswerIndex: 0},
		{Grade: 1, Subject: "英语", Title: "one + two = ?", Options: []string{"two", "three", "four", "five"}, AnswerIndex: 1},

		// 二年级
		{Grade: 2, Subject: "数学", Title: "45 + 27 = ?", Options: []string{"62", "72", "82", "92"}, AnswerIndex: 1},
		{Grade: 2, Subject: "数学", Title: "9 × 6 = ?", Options: []string{"45", "54", "56", "63"}, AnswerIndex: 1},
		{Grade: 2, Subject: "语文", Title: "“闪”字的部首是？", Options: []string{"门", "人", "日", "大"}, AnswerIndex: 0},
		{Grade: 2, Subject: "语文", Title: "“谁知盘中餐”的下一句？", Options: []string{"粒粒皆辛苦", "汗滴禾下土", "锄禾日当午", "春种一粒粟"}, AnswerIndex: 0},
		{Grade: 2, Subject: "英语", Title: "“雨”的英文是？", Options: []string{"rain", "snow", "wind", "cloud"}, AnswerIndex: 0},
		{Grade: 2, Subject: "英语", Title: "I have two ___.", Options: []string{"book", "books", "a book", "the book"}, AnswerIndex: 1},

		// 三年级
		{Grade: 3, Subject: "数学", Title: "48 ÷ 8 = ?", Options: []string{"5", "6", "7", "8"}, AnswerIndex: 1},
		{Grade: 3, Subject: "数学", Title: "3 米 = ? 厘米", Options: []string{"30", "300", "3000", "30000"}, AnswerIndex: 1},
		{Grade: 3, Subject: "语文", Title: "“井底之蛙”比喻？", Options: []string{"见识短浅的人", "井里的青蛙", "喜欢游泳的人", "住在井边的人"}, AnswerIndex: 0},
		{Grade: 3, Subject: "语文", Title: "“一年之计在于春”的下一句？", Options: []string{"一日之计在于晨", "一生之计在于勤", "一家之计在于和", "一寸光阴一寸金"}, AnswerIndex: 0},
		{Grade: 3, Subject: "英语", Title: "“星期五”的英文是？", Options: []string{"Friday", "Monday", "Thursday", "Sunday"}, AnswerIndex: 0},
		{Grade: 3, Subject: "英语", Title: "She ___ a red dress.", Options: []string{"have", "has", "having", "is have"}, AnswerIndex: 1},

		// 四年级
		{Grade: 4, Subject: "数学", Title: "一个数的 5 倍是 45，这个数是？", Options: []string{"7", "8", "9", "10"}, AnswerIndex: 2},
		{Grade: 4, Subject: "数学", Title: "0.5 + 0.25 = ?", Options: []string{"0.55", "0.75", "0.85", "1.0"}, AnswerIndex: 1},
		{Grade: 4, Subject: "语文", Title: "“画蛇添足”告诉我们？", Options: []string{"做多余的事反而不好", "画画要细心", "蛇没有脚", "要多练习"}, AnswerIndex: 0},
		{Grade: 4, Subject: "语文", Title: "“独在异乡为异客”的下一句？", Options: []string{"每逢佳节倍思亲", "遥知兄弟登高处", "遍插茱萸少一人", "乡音无改鬓毛衰"}, AnswerIndex: 0},
		{Grade: 4, Subject: "英语", Title: "“医院”的英文是？", Options: []string{"hospital", "hotel", "library", "museum"}, AnswerIndex: 0},
		{Grade: 4, Subject: "英语", Title: "They ___ playing football.", Options: []string{"is", "am", "are", "be"}, AnswerIndex: 2},

		// 五年级
		{Grade: 5, Subject: "数学", Title: "1/2 + 1/4 = ?", Options: []string{"2/6", "3/4", "1/6", "2/4"}, AnswerIndex: 1},
		{Grade: 5, Subject: "数学", Title: "平行四边形面积 = 底 × ?", Options: []string{"高", "宽", "长", "周长"}, AnswerIndex: 0},
		{Grade: 5, Subject: "语文", Title: "“守株待兔”讽刺的是？", Options: []string{"死守经验不知变通", "爱护动物", "勤劳耕作", "善于等待"}, AnswerIndex: 0},
		{Grade: 5, Subject: "语文", Title: "“欲穷千里目”的下一句？", Options: []string{"更上一层楼", "黄河入海流", "白日依山尽", "一览众山小"}, AnswerIndex: 0},
		{Grade: 5, Subject: "英语", Title: "“星期三”的英文是？", Options: []string{"Wednesday", "Tuesday", "Thursday", "Friday"}, AnswerIndex: 0},
		{Grade: 5, Subject: "英语", Title: "My father ___ TV every evening.", Options: []string{"watch", "watches", "watching", "watched"}, AnswerIndex: 1},

		// 六年级
		{Grade: 6, Subject: "数学", Title: "一个数减少 20% 后是 80，原数是？", Options: []string{"90", "96", "100", "120"}, AnswerIndex: 2},
		{Grade: 6, Subject: "数学", Title: "1 小时 15 分 = ? 分钟", Options: []string{"65", "70", "75", "85"}, AnswerIndex: 2},
		{Grade: 6, Subject: "语文", Title: "“山重水复疑无路”的下一句？", Options: []string{"柳暗花明又一村", "忽如一夜春风来", "水村山郭酒旗风", "两岸青山相对出"}, AnswerIndex: 0},
		{Grade: 6, Subject: "语文", Title: "《西游记》的作者是？", Options: []string{"吴承恩", "施耐庵", "罗贯中", "曹雪芹"}, AnswerIndex: 0},
		{Grade: 6, Subject: "英语", Title: "“假期”的英文是？", Options: []string{"holiday", "weekday", "birthday", "Monday"}, AnswerIndex: 0},
		{Grade: 6, Subject: "英语", Title: "He is taller ___ me.", Options: []string{"then", "than", "as", "that"}, AnswerIndex: 1},

		// 初一
		{Grade: 7, Subject: "数学", Title: "计算 -2 × (-3) = ?", Options: []string{"-6", "6", "-5", "5"}, AnswerIndex: 1},
		{Grade: 7, Subject: "数学", Title: "一个角的补角是 60°，这个角是？", Options: []string{"30°", "60°", "120°", "150°"}, AnswerIndex: 2},
		{Grade: 7, Subject: "语文", Title: "“沾衣欲湿杏花雨”的下一句？", Options: []string{"吹面不寒杨柳风", "春江水暖鸭先知", "草色遥看近却无", "乱花渐欲迷人眼"}, AnswerIndex: 0},
		{Grade: 7, Subject: "语文", Title: "“温故而知新”出自？", Options: []string{"《论语》", "《孟子》", "《大学》", "《中庸》"}, AnswerIndex: 0},
		{Grade: 7, Subject: "英语", Title: "“危险的”英文是？", Options: []string{"dangerous", "delicious", "different", "difficult"}, AnswerIndex: 0},
		{Grade: 7, Subject: "英语", Title: "She ___ English for three years.", Options: []string{"learns", "learned", "has learned", "is learning"}, AnswerIndex: 2},

		// 初二
		{Grade: 8, Subject: "数学", Title: "因式分解 x² - 9 = ?", Options: []string{"(x-3)(x+3)", "(x-9)(x+1)", "(x-3)²", "(x+9)(x-1)"}, AnswerIndex: 0},
		{Grade: 8, Subject: "数学", Title: "若 a+b=5，ab=6，则 a²+b² = ?", Options: []string{"11", "13", "25", "37"}, AnswerIndex: 1},
		{Grade: 8, Subject: "语文", Title: "“沉舟侧畔千帆过”的下一句？", Options: []string{"病树前头万木春", "长风破浪会有时", "柳暗花明又一村", "一览众山小"}, AnswerIndex: 0},
		{Grade: 8, Subject: "语文", Title: "“三顾茅庐”中三次登门拜访的是？", Options: []string{"刘备", "曹操", "孙权", "诸葛亮"}, AnswerIndex: 0},
		{Grade: 8, Subject: "英语", Title: "“污染”的英文是？", Options: []string{"pollution", "population", "polluted", "polite"}, AnswerIndex: 0},
		{Grade: 8, Subject: "英语", Title: "He asked me ___ I could help him.", Options: []string{"that", "if", "which", "who"}, AnswerIndex: 1},

		// 初三
		{Grade: 9, Subject: "数学", Title: "二次函数 y = x² - 2x + 3 的最小值是？", Options: []string{"1", "2", "3", "4"}, AnswerIndex: 1},
		{Grade: 9, Subject: "数学", Title: "半径为 3 的圆面积是？", Options: []string{"3π", "6π", "9π", "12π"}, AnswerIndex: 2},
		{Grade: 9, Subject: "语文", Title: "“长风破浪会有时”的下一句？", Options: []string{"直挂云帆济沧海", "天生我材必有用", "将进酒，杯莫停", "千金散尽还复来"}, AnswerIndex: 0},
		{Grade: 9, Subject: "语文", Title: "《背影》的作者是？", Options: []string{"朱自清", "鲁迅", "冰心", "老舍"}, AnswerIndex: 0},
		{Grade: 9, Subject: "英语", Title: "“成功”的英文是？", Options: []string{"success", "suggest", "support", "suppose"}, AnswerIndex: 0},
		{Grade: 9, Subject: "英语", Title: "Neither he nor I ___ right.", Options: []string{"am", "is", "are", "be"}, AnswerIndex: 0},

		// 高一
		{Grade: 10, Subject: "数学", Title: "函数 y = 2x + 1 的斜率是？", Options: []string{"1", "2", "3", "0"}, AnswerIndex: 1},
		{Grade: 10, Subject: "数学", Title: "cos60° 的值是？", Options: []string{"1/2", "√2/2", "√3/2", "0"}, AnswerIndex: 0},
		{Grade: 10, Subject: "语文", Title: "“师者，所以传道受业解惑也”出自？", Options: []string{"《师说》", "《劝学》", "《论语》", "《孟子》"}, AnswerIndex: 0},
		{Grade: 10, Subject: "语文", Title: "《哈姆雷特》的作者是？", Options: []string{"莎士比亚", "雨果", "托尔斯泰", "巴尔扎克"}, AnswerIndex: 0},
		{Grade: 10, Subject: "英语", Title: "“发展”的英文是？", Options: []string{"development", "develop", "device", "devote"}, AnswerIndex: 0},
		{Grade: 10, Subject: "英语", Title: "Not until he left ___ how much he loved her.", Options: []string{"he realized", "did he realize", "he had realized", "he realizes"}, AnswerIndex: 1},

		// 高二
		{Grade: 11, Subject: "数学", Title: "等比数列 1, 2, 4, … 的第 6 项是？", Options: []string{"16", "32", "64", "128"}, AnswerIndex: 1},
		{Grade: 11, Subject: "数学", Title: "sin²x + cos²x = ?", Options: []string{"0", "1", "2", "sin2x"}, AnswerIndex: 1},
		{Grade: 11, Subject: "语文", Title: "“大江东去，浪淘尽”出自？", Options: []string{"苏轼《念奴娇》", "辛弃疾《永遇乐》", "柳永《雨霖铃》", "李清照《声声慢》"}, AnswerIndex: 0},
		{Grade: 11, Subject: "语文", Title: "《呐喊》的作者是？", Options: []string{"鲁迅", "巴金", "茅盾", "老舍"}, AnswerIndex: 0},
		{Grade: 11, Subject: "英语", Title: "“独立的”英文是？", Options: []string{"independent", "indifferent", "industrial", "indicate"}, AnswerIndex: 0},
		{Grade: 11, Subject: "英语", Title: "The reason ___ he was late is unknown.", Options: []string{"why", "which", "that", "because"}, AnswerIndex: 0},

		// 高三
		{Grade: 12, Subject: "数学", Title: "已知 f(x) = ln x，则 f'(1) = ?", Options: []string{"0", "1", "e", "1/e"}, AnswerIndex: 1},
		{Grade: 12, Subject: "数学", Title: "双曲线 x²/9 - y²/16 = 1 的焦距是？", Options: []string{"5", "8", "10", "12"}, AnswerIndex: 2},
		{Grade: 12, Subject: "语文", Title: "“落霞与孤鹜齐飞”的下一句？", Options: []string{"秋水共长天一色", "长天共秋水一色", "孤鹜与落霞齐飞", "秋水共长天一线"}, AnswerIndex: 0},
		{Grade: 12, Subject: "语文", Title: "《百年孤独》的作者是？", Options: []string{"马尔克斯", "海明威", "博尔赫斯", "略萨"}, AnswerIndex: 0},
		{Grade: 12, Subject: "英语", Title: "“现象”的英文是？", Options: []string{"phenomenon", "phenomena", "philosophy", "photograph"}, AnswerIndex: 0},
		{Grade: 12, Subject: "英语", Title: "___ hard, and you will succeed.", Options: []string{"Work", "Working", "To work", "Worked"}, AnswerIndex: 0},
	}
	return append(base, BuildExtraQuestions()...)
}
