import UploadImg from '/@/components/Upload/Image.vue';

// 第三方组件
import ElementPlus from 'element-plus';
import * as ElementPlusIconsVue from '@element-plus/icons-vue';
import 'element-plus/dist/index.css';

// 导入声明
import { App } from 'vue';

/**
 * 全局组件注册（2026-12 精简）：
 * 业务页面全部按需 import，这里只保留个人中心头像上传仍按全局名使用的 UploadImg。
 * 上游的富文本、代码编辑器、省市区、组织树、日历、分栏等全局组件已随上游页面一并移除。
 */
export default {
	install(app: App) {
		app.component('UploadImg', UploadImg);

		// 导入全部的 element-plus 图标
		for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
			app.component(key, component);
			// 兼容性
			app.component(`ele-${key}`, component);
		}
		app.use(ElementPlus);
	},
};
