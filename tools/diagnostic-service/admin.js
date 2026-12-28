let credential = '', reports = [];
const $ = id => document.getElementById(id);
async function request(url) {
  const response = await fetch(url, { headers: { Authorization: `Bearer ${credential}` }, cache: 'no-store' });
  if (!response.ok) throw Error(`请求失败：HTTP ${response.status}`);
  return response;
}
function status(text) { $('status').textContent = text; }
function render() {
  $('list').replaceChildren();
  for (const item of reports.filter(r => r.id.includes($('find').value.trim()))) {
    const li = document.createElement('li'), button = document.createElement('button');
    button.textContent = `${item.id} · ${new Date(item.created).toLocaleString()} · ${(item.bytes / 1024).toFixed(0)} KB`;
    button.onclick = () => open(item.id);
    li.append(button); $('list').append(li);
  }
}
async function open(id) {
  try {
    const data = await (await request(`/api/reports/${id}`)).json();
    $('report').replaceChildren();
    const title = document.createElement('h2'); title.textContent = id;
    const download = document.createElement('button'); download.textContent = '下载完整 ZIP';
    download.onclick = async () => {
      try {
        const blob = await (await request(`/api/reports/${id}/file`)).blob(), url = URL.createObjectURL(blob);
        const link = document.createElement('a'); link.href = url; link.download = `bili-report-${id}.zip`; link.click();
        setTimeout(() => URL.revokeObjectURL(url), 10000);
      } catch (e) { status(e.message); }
    };
    const summary = document.createElement('pre'); summary.textContent = data.summary;
    $('report').append(title, download, summary);
    for (const entry of [...data.evidence, ...data.logs]) {
      const details = document.createElement('details'), heading = document.createElement('summary'), text = document.createElement('pre');
      heading.textContent = entry.name; text.textContent = entry.text;
      details.append(heading, text); $('report').append(details);
    }
    status('预览只显示最近日志和有大小限制的证据；完整保留内容请下载 ZIP。');
  } catch (e) { status(e.message); }
}
$('login').onsubmit = async event => {
  event.preventDefault(); credential = $('token').value || credential; $('token').value = '';
  try { reports = await (await request('/api/reports')).json(); render(); status(`已读取 ${reports.length} 份报告`); }
  catch (e) { status(e.message); }
};
$('find').oninput = render;
$('logout').onclick = () => { credential = ''; reports = []; $('list').replaceChildren(); $('report').replaceChildren(); status('已退出'); };
