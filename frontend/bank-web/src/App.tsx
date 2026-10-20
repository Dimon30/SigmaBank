import { Button } from '@alfalab/core-components-button';
import { Gap } from '@alfalab/core-components-gap';
import { Plate } from '@alfalab/core-components-plate';
import { Typography } from '@alfalab/core-components-typography';
import { SystemStatus } from '@smartcredit/shared';

export function App() {
  return (
    <main style={{ maxWidth: 960, margin: '0 auto', padding: '48px 16px' }}>
      <Typography.TitleResponsive tag='h1' view='large' font='system'>
        Рабочее место кредитного аналитика
      </Typography.TitleResponsive>
      <Gap size={16} />
      <Plate view='common' title='Каркас запущен'>
        Здесь будут очередь заявок, досье и решения.
      </Plate>
      <Gap size={24} />
      <Button view='primary' size={48}>
        Продолжить
      </Button>
      <Gap size={24} />
      <SystemStatus />
    </main>
  );
}
