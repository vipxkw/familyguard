package api

// 设备详情页的分页尺寸：应用清单按需求默认 10 条一页，日志 20 条一页。
const (
	deviceAppPageSize = 10
	deviceLogPageSize = 20
)

// pageCount 返回总页数，至少 1 页。
func pageCount(total, size int) int {
	if size <= 0 {
		return 1
	}
	pages := (total + size - 1) / size
	if pages < 1 {
		return 1
	}
	return pages
}

// pageLinks 生成「1 … 4 5 [6] 7 8 … 43」式的页码链，当前页左右各两页。
func pageLinks(current, pages int, href func(int) string) []pageLink {
	if pages < 1 {
		pages = 1
	}
	if current < 1 {
		current = 1
	}
	if current > pages {
		current = pages
	}
	out := make([]pageLink, 0, 9)
	add := func(n int) {
		out = append(out, pageLink{Num: n, Href: href(n), Current: n == current})
	}
	start, end := current-2, current+2
	if start < 1 {
		start = 1
	}
	if end > pages {
		end = pages
	}
	if start > 1 {
		add(1)
		if start > 2 {
			out = append(out, pageLink{Gap: true})
		}
	}
	for n := start; n <= end; n++ {
		add(n)
	}
	if end < pages {
		if end < pages-1 {
			out = append(out, pageLink{Gap: true})
		}
		add(pages)
	}
	return out
}

// clampPage 把页码夹到 [1, pages] 区间，越界时回落到边界页。
func clampPage(page, pages int) int {
	if pages < 1 {
		pages = 1
	}
	if page < 1 {
		return 1
	}
	if page > pages {
		return pages
	}
	return page
}

// boolPtr 方便给「只看系统应用 / 只看用户应用」这类可选过滤条件传值。
func boolPtr(v bool) *bool { return &v }
